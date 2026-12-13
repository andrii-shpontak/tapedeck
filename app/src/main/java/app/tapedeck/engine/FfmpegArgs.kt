package app.tapedeck.engine

data class AudioTags(
    val title: String,
    val album: String? = null,
    val track: Int? = null,
    val artist: String? = null,
    val genre: String? = null,
) {
    fun ytDlpFields(): List<String> = listOfNotNull(
        "title=${shlexQuote(title)}",
        album?.let { "album=${shlexQuote(it)}" },
        track?.let { "track=$it" },
        artist?.let { "artist=${shlexQuote(it)}" },
        genre?.let { "genre=${shlexQuote(it)}" },
    )

    fun ffmpegFields(): List<String> = listOfNotNull(
        "title=$title",
        album?.let { "album=$it" },
        track?.let { "track=$it" },
        artist?.let { "artist=$it" },
        genre?.let { "genre=$it" },
    )
}

object FfmpegArgs {
    const val OUTPUT_FORMAT = "mp3"

    // The output name may end in .part, so the muxer is named explicitly instead of inferred from the extension.
    fun mp3(input: String, output: String, tags: AudioTags?): List<String> = buildList {
        addAll(listOf("-y", "-hide_banner", "-nostdin", "-nostats", "-progress", "pipe:1"))
        addAll(listOf("-i", input, "-map", "0:a:0"))
        addAll(listOf("-codec:a", "libmp3lame", "-q:a", "0"))
        addAll(listOf("-id3v2_version", "3", "-write_id3v1", "1"))
        tags?.ffmpegFields()?.forEach { addAll(listOf("-metadata", it)) }
        addAll(listOf("-f", OUTPUT_FORMAT, output))
    }
}
