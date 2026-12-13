package app.tapedeck.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Insert
    suspend fun insert(book: BookEntity): Long

    @Update
    suspend fun update(book: BookEntity)

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun get(id: Long): BookEntity?

    @Query("SELECT * FROM books WHERE id = :id")
    fun observe(id: Long): Flow<BookEntity?>

    @Query("SELECT * FROM books ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT folderName FROM books")
    suspend fun folderNames(): List<String>

    @Query(
        """
        SELECT b.id AS id, b.name AS name, b.author AS author,
            COUNT(d.id) AS total,
            COALESCE(SUM(CASE WHEN d.status = 'DONE' THEN 1 ELSE 0 END), 0) AS done,
            COALESCE(SUM(CASE WHEN d.status = 'RUNNING' THEN 1 ELSE 0 END), 0) AS running,
            COALESCE(SUM(CASE WHEN d.status = 'QUEUED' THEN 1 ELSE 0 END), 0) AS queued,
            COALESCE(SUM(CASE WHEN d.status = 'FAILED' THEN 1 ELSE 0 END), 0) AS failed
        FROM books b LEFT JOIN downloads d ON d.bookId = b.id
        GROUP BY b.id
        ORDER BY b.createdAt DESC
        """,
    )
    fun observeSummaries(): Flow<List<BookSummary>>
}

@Dao
interface DownloadDao {
    @Insert
    suspend fun insert(download: DownloadEntity): Long

    @Insert
    suspend fun insertAll(downloads: List<DownloadEntity>): List<Long>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun get(id: Long): DownloadEntity?

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM downloads WHERE bookId = :bookId ORDER BY position ASC, id ASC")
    fun observeBookParts(bookId: Long): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE bookId = :bookId ORDER BY position ASC, id ASC")
    suspend fun bookParts(bookId: Long): List<DownloadEntity>

    @Query("SELECT COUNT(*) FROM downloads WHERE bookId = :bookId")
    suspend fun partCount(bookId: Long): Int

    @Query("SELECT COALESCE(MAX(position), 0) FROM downloads WHERE bookId = :bookId")
    suspend fun maxPosition(bookId: Long): Int

    @Query("SELECT * FROM downloads WHERE kind = :kind ORDER BY createdAt DESC, id DESC")
    fun observeByKind(kind: String): Flow<List<DownloadEntity>>

    @Query("UPDATE downloads SET position = :position WHERE id = :id")
    suspend fun updatePosition(id: Long, position: Int)

    @Query("UPDATE downloads SET displayName = :displayName WHERE id = :id")
    suspend fun updateDisplayName(id: Long, displayName: String)

    @Query("UPDATE downloads SET outputUri = :uri, outputFileName = :fileName WHERE id = :id")
    suspend fun updateOutput(id: Long, uri: String, fileName: String)

    @Query("SELECT * FROM downloads WHERE status = 'QUEUED' ORDER BY queuedAt ASC, id ASC LIMIT 1")
    suspend fun nextQueued(): DownloadEntity?

    @Query("SELECT COUNT(*) FROM downloads WHERE status IN ('QUEUED', 'RUNNING')")
    suspend fun countActive(): Int

    @Query("SELECT id FROM downloads WHERE status IN ('QUEUED', 'RUNNING')")
    suspend fun activeIds(): List<Long>

    @Query("SELECT COUNT(*) FROM downloads WHERE status = 'RUNNING'")
    suspend fun countRunning(): Int

    @Query("SELECT COUNT(*) FROM downloads WHERE status = 'RUNNING'")
    fun observeRunningCount(): Flow<Int>

    @Query("UPDATE downloads SET status = 'QUEUED' WHERE status = 'RUNNING'")
    suspend fun resetRunning(): Int

    @Query(
        "UPDATE downloads SET status = 'QUEUED', progress = 0, etaSeconds = NULL, error = NULL, " +
            "queuedAt = :queuedAt WHERE id = :id AND status IN ('DRAFT', 'FAILED', 'CANCELLED')",
    )
    suspend fun setQueued(id: Long, queuedAt: Long): Int

    @Query("UPDATE downloads SET status = 'CANCELLED', etaSeconds = NULL WHERE id = :id AND status IN ('QUEUED', 'RUNNING')")
    suspend fun cancelActive(id: Long): Int

    @Query("UPDATE downloads SET status = 'RUNNING', progress = 0, etaSeconds = NULL, error = NULL WHERE id = :id AND status = 'QUEUED'")
    suspend fun markRunning(id: Long): Int

    @Query("UPDATE downloads SET progress = :progress, etaSeconds = :etaSeconds WHERE id = :id AND status = 'RUNNING'")
    suspend fun updateProgress(id: Long, progress: Float, etaSeconds: Long?): Int

    @Query(
        "UPDATE downloads SET status = 'DONE', progress = 100, etaSeconds = NULL, error = NULL, " +
            "outputUri = :uri, outputFileName = :fileName WHERE id = :id AND status = 'RUNNING'",
    )
    suspend fun markDone(id: Long, uri: String, fileName: String): Int

    @Query("UPDATE downloads SET status = 'FAILED', etaSeconds = NULL, error = :error WHERE id = :id AND status = 'RUNNING'")
    suspend fun markFailed(id: Long, error: String): Int

    @Query("UPDATE downloads SET status = 'QUEUED', progress = 0, etaSeconds = NULL WHERE id = :id AND status = 'RUNNING'")
    suspend fun requeueRunning(id: Long): Int

    @Query("UPDATE downloads SET status = 'CANCELLED', etaSeconds = NULL WHERE id = :id AND status = 'RUNNING'")
    suspend fun markCancelledIfRunning(id: Long): Int
}
