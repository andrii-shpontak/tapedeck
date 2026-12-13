package app.tapedeck.data

enum class DownloadKind { BOOK_PART, MUSIC, VIDEO }

enum class DownloadStatus { QUEUED, RUNNING, DONE, FAILED, CANCELLED }

enum class VideoFormat(val audioOnly: Boolean) {
    MP4(false),
    WEBM(false),
    MP3(true),
    M4A(true),
}
