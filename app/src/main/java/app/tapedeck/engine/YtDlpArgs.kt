package app.tapedeck.engine

data class Arg(val option: String, val value: String? = null)

object VideoPresets {
    const val BEST = "best"
    const val AUDIO = "audio"
    val heights: List<Int> = listOf(1080, 720, 480, 360)

    fun availableKeys(maxHeight: Int?): List<String> {
        val limit = maxHeight ?: Int.MAX_VALUE
        return listOf(BEST) + heights.filter { it <= limit }.map { it.toString() } + AUDIO
    }

    fun formatSelector(key: String): String {
        val height = key.toIntOrNull()
        return if (height != null && height in heights) {
            "bv*[height<=$height]+ba/b[height<=$height]"
        } else {
            "bv*+ba/b"
        }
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
    ): List<Arg> = common(outputTemplate) + audio() + Arg("--embed-metadata") + metadata(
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
        return common(outputTemplate) + audio() + Arg("--embed-metadata") + metadata(
            field("title", title),
            artist?.let { field("artist", it) },
        )
    }

    fun video(outputTemplate: String, presetKey: String): List<Arg> =
        if (presetKey == VideoPresets.AUDIO) {
            common(outputTemplate) + audio()
        } else {
            common(outputTemplate) + Arg("-f", VideoPresets.formatSelector(presetKey)) +
                Arg("--merge-output-format", "mp4")
        }

    private fun common(outputTemplate: String): List<Arg> = listOf(
        Arg("--no-mtime"),
        Arg("--no-playlist"),
        Arg("--newline"),
        Arg("-o", outputTemplate),
    )

    private fun audio(): List<Arg> = listOf(
        Arg("-x"),
        Arg("--audio-format", "mp3"),
        Arg("--audio-quality", "0"),
    )

    private fun field(key: String, value: String): String = "$key=${shlexQuote(value)}"

    private fun metadata(vararg fields: String?): Arg =
        Arg("--ppa", "Metadata+ffmpeg_o:" + fields.filterNotNull().joinToString(" ") { "-metadata $it" })
}
