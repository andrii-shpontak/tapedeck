package app.tapedeck.engine

data class ArtistTitle(val artist: String?, val title: String)

private val ARTIST_TITLE_SEPARATOR = Regex("\\s[-–—]\\s")

fun shlexQuote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"

fun splitArtistTitle(name: String): ArtistTitle {
    val trimmed = name.trim()
    val match = ARTIST_TITLE_SEPARATOR.find(trimmed) ?: return ArtistTitle(null, trimmed)
    val artist = trimmed.substring(0, match.range.first).trim()
    val title = trimmed.substring(match.range.last + 1).trim()
    return if (artist.isEmpty() || title.isEmpty()) ArtistTitle(null, trimmed) else ArtistTitle(artist, title)
}

private val URL_PATTERN = Regex("https?://[^\\s<>\"]+")

fun extractFirstUrl(text: String): String? {
    val raw = URL_PATTERN.find(text)?.value ?: return null
    val cleaned = raw.trimEnd('.', ',', ';', ')', ']', '!', '?')
    return cleaned.ifEmpty { null }
}

const val MAX_ERROR_LENGTH = 500

fun extractErrorLine(stderr: String): String? {
    val lines = stderr.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    val line = lines.lastOrNull { it.startsWith("ERROR:") } ?: lines.lastOrNull() ?: return null
    return line.take(MAX_ERROR_LENGTH)
}
