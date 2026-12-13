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

    @Query("SELECT folderName FROM books")
    suspend fun folderNames(): List<String>

    @Query(
        """
        SELECT b.id AS id, b.name AS name, b.author AS author,
            COUNT(d.id) AS total,
            COALESCE(SUM(CASE WHEN d.status = 'DONE' THEN 1 ELSE 0 END), 0) AS done
        FROM books b LEFT JOIN downloads d ON d.bookId = b.id
        GROUP BY b.id
        ORDER BY b.createdAt DESC
        """,
    )
    fun observeSummaries(): Flow<List<BookSummary>>

    // A book stays reachable from History whenever none of its parts is queued or running, even with no DONE part.
    @Query(
        """
        SELECT b.id AS id, b.name AS name, b.author AS author,
            COUNT(d.id) AS total,
            COALESCE(SUM(CASE WHEN d.status = 'DONE' THEN 1 ELSE 0 END), 0) AS done,
            COALESCE(SUM(CASE WHEN d.status = 'DONE' THEN d.fileSizeBytes ELSE 0 END), 0) AS sizeBytes,
            COALESCE(MAX(COALESCE(d.completedAt, d.createdAt)), b.createdAt) AS lastCompletedAt
        FROM books b LEFT JOIN downloads d ON d.bookId = b.id
        GROUP BY b.id
        HAVING SUM(CASE WHEN d.status IN ('QUEUED', 'RUNNING') THEN 1 ELSE 0 END) = 0
            OR SUM(CASE WHEN d.status = 'DONE' THEN 1 ELSE 0 END) > 0
        """,
    )
    fun observeHistory(): Flow<List<BookHistory>>
}

@Dao
interface DownloadDao {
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

    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED', 'RUNNING', 'FAILED')")
    fun observeActivity(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status IN ('DONE', 'CANCELLED') AND kind != 'BOOK_PART'")
    fun observeFinishedLoose(): Flow<List<DownloadEntity>>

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

    @Query("SELECT id FROM downloads WHERE status = 'FAILED' ORDER BY createdAt ASC, id ASC")
    suspend fun failedIds(): List<Long>

    @Query("SELECT COUNT(*) FROM downloads WHERE status = 'RUNNING'")
    suspend fun countRunning(): Int

    @Query("SELECT COUNT(*) FROM downloads WHERE status = 'RUNNING'")
    fun observeRunningCount(): Flow<Int>

    @Query("UPDATE downloads SET status = 'QUEUED', stage = NULL WHERE status = 'RUNNING'")
    suspend fun resetRunning(): Int

    @Query(
        "UPDATE downloads SET status = 'QUEUED', stage = NULL, progress = 0, etaSeconds = NULL, error = NULL, " +
            "queuedAt = :queuedAt WHERE id = :id AND status IN ('FAILED', 'CANCELLED')",
    )
    suspend fun setQueued(id: Long, queuedAt: Long): Int

    @Query("UPDATE downloads SET status = 'CANCELLED', stage = NULL, etaSeconds = NULL WHERE id = :id AND status IN ('QUEUED', 'RUNNING')")
    suspend fun cancelActive(id: Long): Int

    @Query("UPDATE downloads SET status = 'RUNNING', stage = 'DOWNLOADING', progress = 0, etaSeconds = NULL, error = NULL " +
            "WHERE id = :id AND status = 'QUEUED'")
    suspend fun markRunning(id: Long): Int

    @Query(
        "UPDATE downloads SET stage = :stage, progress = :progress, etaSeconds = :etaSeconds " +
            "WHERE id = :id AND status = 'RUNNING'",
    )
    suspend fun updateStage(id: Long, stage: DownloadStage, progress: Float, etaSeconds: Long?): Int

    @Query(
        "UPDATE downloads SET status = 'DONE', stage = NULL, progress = 100, etaSeconds = NULL, error = NULL, " +
            "outputUri = :uri, outputFileName = :fileName, fileSizeBytes = :sizeBytes, " +
            "completedAt = :completedAt WHERE id = :id AND status = 'RUNNING'",
    )
    suspend fun markDone(id: Long, uri: String, fileName: String, sizeBytes: Long, completedAt: Long): Int

    @Query("UPDATE downloads SET status = 'FAILED', stage = NULL, etaSeconds = NULL, error = :error WHERE id = :id AND status = 'RUNNING'")
    suspend fun markFailed(id: Long, error: String): Int

    @Query("UPDATE downloads SET status = 'QUEUED', stage = NULL, progress = 0, etaSeconds = NULL WHERE id = :id AND status = 'RUNNING'")
    suspend fun requeueRunning(id: Long): Int

    @Query("UPDATE downloads SET status = 'CANCELLED', stage = NULL, etaSeconds = NULL WHERE id = :id AND status = 'RUNNING'")
    suspend fun markCancelledIfRunning(id: Long): Int
}
