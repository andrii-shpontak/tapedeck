package app.tapedeck.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "books",
    indices = [Index(value = ["folderName"], unique = true)],
)
data class BookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val author: String? = null,
    val folderName: String,
    val createdAt: Long,
)

@Entity(
    tableName = "downloads",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["bookId"]), Index(value = ["status"])],
)
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: DownloadKind,
    val bookId: Long? = null,
    val position: Int = 0,
    val url: String,
    val sourceTitle: String? = null,
    val displayName: String,
    val artist: String? = null,
    val subfolder: String? = null,
    val videoFormat: VideoFormat? = null,
    val videoQuality: String? = null,
    val audioFormat: AudioFormat? = null,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val stage: DownloadStage? = null,
    val progress: Float = 0f,
    val etaSeconds: Long? = null,
    val error: String? = null,
    val outputUri: String? = null,
    val outputFileName: String? = null,
    val fileSizeBytes: Long? = null,
    val queuedAt: Long? = null,
    val completedAt: Long? = null,
    val createdAt: Long,
)

data class BookSummary(
    val id: Long,
    val name: String,
    val author: String?,
    val total: Int,
    val done: Int,
)

data class BookHistory(
    val id: Long,
    val name: String,
    val author: String?,
    val total: Int,
    val done: Int,
    val sizeBytes: Long,
    val lastCompletedAt: Long,
)
