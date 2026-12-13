package app.tapedeck.engine

import app.tapedeck.data.VideoFormat

data class Arg(val option: String, val value: String? = null)

object VideoPresets {
    const val BEST = "best"
    val heights: List<Int> = listOf(1080, 720, 480, 360)

    fun availableKeys(maxHeight: Int?): List<String> {
        val limit = maxHeight ?: Int.MAX_VALUE
        return listOf(BEST) + heights.filter { it <= limit }.map { it.toString() }
    }

    fun height(key: String): Int? = key.toIntOrNull()?.takeIf { it in heights }

    fun mp4Selector(key: String): String {
        val height = height(key)
        return if (height != null) "bv*[height<=$height]+ba/b[height<=$height]" else "bv*+ba/b"
    }

    fun webmSelector(key: String): String {
        val height = height(key) ?: return "bv*[ext=webm]+ba[ext=webm]/b[ext=webm]/bv*+ba/b"
        return "bv*[ext=webm][height<=$height]+ba[ext=webm]/b[ext=webm][height<=$height]/" +
            "bv*[height<=$height]+ba/b[height<=$height]"
    }
}

object YtDlpArgs {
    const val AUDIOBOOK_GENRE = "Audiobook"

    fun probe(): List<Arg> = listOf(Arg("--flat-playlist"), Arg("--dump-single-json"))

    fun bookPart(
        outputTemplate: String,
        displayName: String,
        bookName: String,
        author: String?,
        position: Int,
    ): List<Arg> = common(outputTemplate) + audio("mp3") + Arg("--embed-metadata") + metadata(
        field("title", displayName),
        field("album", bookName),
        "track=$position",
        author?.takeIf { it.isNotBlank() }?.let { field("artist", it) },
        field("genre", AUDIOBOOK_GENRE),
    )

    fun music(outputTemplate: String, displayName: String, explicitArtist: String?): List<Arg> {
        val split = splitArtistTitle(displayName)
        val explicit = explicitArtist?.trim()?.takeIf { it.isNotEmpty() }
        val artist = explicit ?: split.artist
        val splitArtist = split.artist
        val title = if (explicit == null || (splitArtist != null && splitArtist.equals(explicit, ignoreCase = true))) {
            split.title
        } else {
            displayName.trim()
        }
        return common(outputTemplate) + audio("mp3") + Arg("--embed-metadata") + metadata(
            field("title", title),
            artist?.let { field("artist", it) },
        )
    }

    fun video(outputTemplate: String, format: VideoFormat, qualityKey: String): List<Arg> = when (format) {
        VideoFormat.MP4 -> common(outputTemplate) +
            Arg("-f", VideoPresets.mp4Selector(qualityKey)) + Arg("--merge-output-format", "mp4")
        VideoFormat.WEBM -> common(outputTemplate) +
            Arg("-f", VideoPresets.webmSelector(qualityKey)) + Arg("--merge-output-format", "webm/mkv")
        VideoFormat.MP3 -> common(outputTemplate) + audio("mp3")
        VideoFormat.M4A -> common(outputTemplate) + Arg("-f", "ba[ext=m4a]/ba") + audio("m4a")
    }

    private fun common(outputTemplate: String): List<Arg> = listOf(
        Arg("--no-mtime"),
        Arg("--no-playlist"),
        Arg("--newline"),
        Arg("-o", outputTemplate),
    )

    private fun audio(codec: String): List<Arg> = listOf(
        Arg("-x"),
        Arg("--audio-format", codec),
        Arg("--audio-quality", "0"),
    )

    private fun field(key: String, value: String): String = "$key=${shlexQuote(value)}"

    private fun metadata(vararg fields: String?): Arg =
        Arg("--ppa", "Metadata+ffmpeg_o:" + fields.filterNotNull().joinToString(" ") { "-metadata $it" })
}
