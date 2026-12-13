package app.tapedeck.storage

data class Rename(val id: Long, val from: String, val temp: String, val to: String)

object Naming {
    const val AUDIOBOOKS_DIR = "audiobooks"
    const val MUSIC_DIR = "music"
    const val VIDEO_DIR = "video"
    const val FALLBACK_NAME = "без назви"
    const val MAX_NAME_LENGTH = 120

    private val FORBIDDEN_OR_CONTROL = Regex("[\\\\/:*?\"<>|\\p{Cc}]")
    private val WHITESPACE = Regex("\\s+")

    fun sanitizeFileName(raw: String): String {
        val spaced = raw.replace(WHITESPACE, " ")
        val stripped = spaced.replace(FORBIDDEN_OR_CONTROL, "").replace(WHITESPACE, " ")
        val trimmed = trimEdges(stripped)
        val cut = trimEdges(cutOnCodePoint(trimmed, MAX_NAME_LENGTH))
        return cut.ifEmpty { FALLBACK_NAME }
    }

    fun partDigits(partCount: Int): Int = maxOf(2, partCount.toString().length)

    fun partFileName(position: Int, displayName: String, partCount: Int, extension: String = "mp3"): String {
        val number = position.toString().padStart(partDigits(partCount), '0')
        return "$number - ${sanitizeFileName(displayName)}.$extension"
    }

    fun fileName(displayName: String, extension: String): String =
        "${sanitizeFileName(displayName)}.$extension"

    fun uniqueFileName(fileName: String, taken: Set<String>): String {
        if (fileName !in taken) return fileName
        val dot = fileName.lastIndexOf('.')
        val stem = if (dot > 0) fileName.substring(0, dot) else fileName
        val extension = if (dot > 0) fileName.substring(dot) else ""
        var counter = 2
        while ("$stem ($counter)$extension" in taken) counter++
        return "$stem ($counter)$extension"
    }

    fun uniqueFolderName(base: String, taken: Collection<String>): String {
        val lowered = taken.map { it.lowercase() }.toSet()
        if (base.lowercase() !in lowered) return base
        var counter = 2
        while ("$base ($counter)".lowercase() in lowered) counter++
        return "$base ($counter)"
    }

    fun tempName(id: Long): String = ".~tapedeck-$id.tmp"

    fun planRenames(
        current: List<Pair<Long, String>>,
        desired: List<Pair<Long, String>>,
    ): List<Rename> {
        val desiredById = desired.toMap()
        return current.mapNotNull { (id, name) ->
            val target = desiredById[id]
            if (target == null || target == name) null else Rename(id, name, tempName(id), target)
        }
    }

    private fun trimEdges(s: String): String = s.trim { it == '.' || it.isWhitespace() }

    private fun cutOnCodePoint(s: String, maxLength: Int): String {
        if (s.length <= maxLength) return s
        var end = maxLength
        if (Character.isHighSurrogate(s[end - 1]) && Character.isLowSurrogate(s[end])) end--
        return s.substring(0, end)
    }
}
