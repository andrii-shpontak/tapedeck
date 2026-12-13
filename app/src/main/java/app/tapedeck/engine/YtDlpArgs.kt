package app.tapedeck.engine

import app.tapedeck.data.AudioFormat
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

    fun bookTags(displayName: String, bookName: String, author: String?, position: Int): AudioTags = AudioTags(
        title = displayName,
        album = bookName,
        track = position,
        artist = author?.takeIf { it.isNotBlank() },
        genre = AUDIOBOOK_GENRE,
    )

    fun musicTags(displayName: String, explicitArtist: String?): AudioTags {
        val split = splitArtistTitle(displayName)
        val explicit = explicitArtist?.trim()?.takeIf { it.isNotEmpty() }
        val artist = explicit ?: split.artist
        val splitArtist = split.artist
        val title = if (explicit == null || (splitArtist != null && splitArtist.equals(explicit, ignoreCase = true))) {
            split.title
        } else {
            displayName.trim()
        }
        return AudioTags(title = title, artist = artist)
    }

    fun bookPart(
        outputTemplate: String,
        displayName: String,
        bookName: String,
        author: String?,
        position: Int,
        format: AudioFormat,
    ): List<Arg> = audioDownload(outputTemplate, format, bookTags(displayName, bookName, author, position))

    fun music(
        outputTemplate: String,
        displayName: String,
        explicitArtist: String?,
        format: AudioFormat,
    ): List<Arg> = audioDownload(outputTemplate, format, musicTags(displayName, explicitArtist))

    fun video(outputTemplate: String, format: VideoFormat, qualityKey: String): List<Arg> = when (format) {
        VideoFormat.MP4 -> common(outputTemplate) +
            Arg("-f", VideoPresets.mp4Selector(qualityKey)) + Arg("--merge-output-format", "mp4")
        VideoFormat.WEBM -> common(outputTemplate) +
            Arg("-f", VideoPresets.webmSelector(qualityKey)) + Arg("--merge-output-format", "webm/mkv")
        VideoFormat.MP3 -> common(outputTemplate) + Arg("-f", MP3_SOURCE_SELECTOR)
        VideoFormat.M4A -> common(outputTemplate) + Arg("-f", "ba[ext=m4a]/ba") + extract("m4a")
    }

    // M4A: yt-dlp remuxes an m4a source in seconds and writes the tags itself.
    // MP3: yt-dlp only downloads; the app runs FFmpeg so the transcode has real progress. --embed-metadata
    // writes the video URL into the intermediate file's `comment`; FFmpeg copies global metadata by default,
    // so it reaches the MP3.
    private fun audioDownload(outputTemplate: String, format: AudioFormat, tags: AudioTags): List<Arg> = when (format) {
        AudioFormat.M4A -> common(outputTemplate) + Arg("-f", M4A_SELECTOR) + extract("m4a") +
            Arg("--embed-metadata") + metadata(tags)
        AudioFormat.MP3 -> common(outputTemplate) + Arg("-f", MP3_SOURCE_SELECTOR) + Arg("--embed-metadata")
    }

    private const val M4A_SELECTOR = "bestaudio[ext=m4a]/bestaudio"
    private const val MP3_SOURCE_SELECTOR = "bestaudio/best"

    private fun common(outputTemplate: String): List<Arg> = listOf(
        Arg("--no-mtime"),
        Arg("--no-playlist"),
        Arg("--newline"),
        Arg("-o", outputTemplate),
    )

    private fun extract(codec: String): List<Arg> = listOf(
        Arg("-x"),
        Arg("--audio-format", codec),
        Arg("--audio-quality", "0"),
    )

    private fun metadata(tags: AudioTags): Arg =
        Arg("--ppa", "Metadata+ffmpeg_o:" + tags.ytDlpFields().joinToString(" ") { "-metadata $it" })
}
