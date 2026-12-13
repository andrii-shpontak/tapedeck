package app.tapedeck.storage

object FileTypes {
    const val FALLBACK_MIME = "application/octet-stream"

    fun mimeFor(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        else -> FALLBACK_MIME
    }
}
