package app.tapedeck.engine

import org.json.JSONException
import org.json.JSONObject

data class ProbeEntry(val url: String, val title: String, val durationSeconds: Long?)

sealed interface ProbeResult {
    data class Single(
        val title: String,
        val durationSeconds: Long?,
        val heights: List<Int>,
    ) : ProbeResult

    data class Playlist(val title: String, val entries: List<ProbeEntry>) : ProbeResult

    data class Failure(val message: String, val detail: String?) : ProbeResult
}

object ProbeParser {
    const val MSG_FAILED = "Не вдалося отримати дані за посиланням"
    const val MSG_BAD_RESPONSE = "Не вдалося розібрати відповідь yt-dlp"
    const val MSG_EMPTY_PLAYLIST = "Плейлист порожній"
    private const val YOUTUBE_WATCH = "https://www.youtube.com/watch?v="

    fun failure(stderr: String): ProbeResult.Failure =
        ProbeResult.Failure(MSG_FAILED, extractErrorLine(stderr))

    fun parse(json: String): ProbeResult {
        val root = try {
            JSONObject(json)
        } catch (e: JSONException) {
            return ProbeResult.Failure(MSG_BAD_RESPONSE, e.message)
        }
        return if (root.stringOrNull("_type") == "playlist") parsePlaylist(root) else parseSingle(root)
    }

    private fun parsePlaylist(root: JSONObject): ProbeResult {
        val array = root.optJSONArray("entries")
        val entries = mutableListOf<ProbeEntry>()
        if (array != null) {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val url = entryUrl(item) ?: continue
                entries += ProbeEntry(
                    url = url,
                    title = item.stringOrNull("title") ?: url,
                    durationSeconds = item.numberOrNull("duration")?.toLong(),
                )
            }
        }
        if (entries.isEmpty()) return ProbeResult.Failure(MSG_EMPTY_PLAYLIST, null)
        return ProbeResult.Playlist(root.stringOrNull("title").orEmpty(), entries)
    }

    private fun entryUrl(item: JSONObject): String? {
        item.stringOrNull("url")?.let { return it }
        val id = item.stringOrNull("id") ?: return null
        return if (item.stringOrNull("ie_key") == "Youtube") YOUTUBE_WATCH + id else null
    }

    private fun parseSingle(root: JSONObject): ProbeResult {
        val heights = sortedSetOf<Int>()
        val formats = root.optJSONArray("formats")
        if (formats != null) {
            for (i in 0 until formats.length()) {
                val format = formats.optJSONObject(i) ?: continue
                if (format.stringOrNull("vcodec") == "none") continue
                val height = format.optInt("height", 0)
                if (height > 0) heights += height
            }
        }
        return ProbeResult.Single(
            title = root.stringOrNull("title") ?: root.stringOrNull("id") ?: "без назви",
            durationSeconds = root.numberOrNull("duration")?.toLong(),
            heights = heights.sortedDescending(),
        )
    }

    private fun JSONObject.stringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private fun JSONObject.numberOrNull(key: String): Double? =
        if (isNull(key)) null else optDouble(key, Double.NaN).takeIf { !it.isNaN() }
}
