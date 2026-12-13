package app.tapedeck.data

enum class DownloadKind { BOOK_PART, MUSIC, VIDEO }

enum class DownloadStatus { QUEUED, RUNNING, DONE, FAILED, CANCELLED }

enum class AudioFormat(val extension: String) { M4A("m4a"), MP3("mp3") }

enum class DownloadStage { DOWNLOADING, PROCESSING, SAVING }

enum class VideoFormat(val audioOnly: Boolean) {
    MP4(false),
    WEBM(false),
    MP3(true),
    M4A(true),
    ;

    val audioFormat: AudioFormat?
        get() = when (this) {
            MP4, WEBM -> null
            MP3 -> AudioFormat.MP3
            M4A -> AudioFormat.M4A
        }
}
