package app.tapedeck.data

import androidx.room.withTransaction
import app.tapedeck.engine.YtDlp
import app.tapedeck.storage.Naming
import app.tapedeck.storage.Storage
import app.tapedeck.work.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class PartDraft(val url: String, val title: String)

data class MusicDraft(
    val url: String,
    val sourceTitle: String?,
    val displayName: String,
    val artist: String? = null,
)

data class VideoDraft(
    val url: String,
    val sourceTitle: String?,
    val displayName: String,
)

class Repository(
    private val db: AppDatabase,
    private val storage: Storage,
    private val scheduler: Scheduler,
    private val ytDlp: YtDlp,
) {
    private val books = db.bookDao()
    private val downloads = db.downloadDao()

    // Serializes everything that adds, renames or removes files inside a book folder.
    internal val renumberMutex = Mutex()

    fun observeBooks(): Flow<List<BookSummary>> = books.observeSummaries()

    fun observeBook(bookId: Long): Flow<BookEntity?> = books.observe(bookId)

    fun observeParts(bookId: Long): Flow<List<DownloadEntity>> = downloads.observeBookParts(bookId)

    fun observeMusic(): Flow<List<DownloadEntity>> = downloads.observeByKind(DownloadKind.MUSIC.name)

    fun observeVideo(): Flow<List<DownloadEntity>> = downloads.observeByKind(DownloadKind.VIDEO.name)

    suspend fun createBook(name: String, author: String?): Long = db.withTransaction<Long> {
        val clean = name.trim()
        val folder = Naming.uniqueFolderName(Naming.sanitizeFileName(clean), books.folderNames())
        books.insert(
            BookEntity(
                name = clean,
                author = author?.trim()?.takeIf { it.isNotEmpty() },
                folderName = folder,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun updateBook(bookId: Long, name: String, author: String?) {
        val book = books.get(bookId) ?: return
        val clean = name.trim()
        if (clean.isEmpty()) return
        books.update(book.copy(name = clean, author = author?.trim()?.takeIf { it.isNotEmpty() }))
    }

    suspend fun deleteBook(bookId: Long, deleteFiles: Boolean) {
        val book = books.get(bookId) ?: return
        downloads.bookParts(bookId)
            .filter { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.RUNNING }
            .forEach { cancel(it.id) }
        books.delete(bookId)
        if (deleteFiles) {
            renumberMutex.withLock {
                withContext(Dispatchers.IO) { storage.deleteBookFolder(book.folderName) }
            }
        }
    }

    suspend fun addBookPart(bookId: Long, url: String, title: String) {
        addBookParts(bookId, listOf(PartDraft(url, title)))
    }

    suspend fun addBookParts(bookId: Long, drafts: List<PartDraft>) {
        if (drafts.isEmpty()) return
        db.withTransaction<Unit> {
            var position = downloads.maxPosition(bookId)
            val now = System.currentTimeMillis()
            val rows = drafts.map { draft ->
                position++
                val title = draft.title.trim()
                DownloadEntity(
                    kind = DownloadKind.BOOK_PART,
                    bookId = bookId,
                    position = position,
                    url = draft.url,
                    sourceTitle = title.ifEmpty { null },
                    displayName = title.ifEmpty { "Частина $position" },
                    status = DownloadStatus.DRAFT,
                    createdAt = now,
                )
            }
            downloads.insertAll(rows)
        }
        renumberBook(bookId)
    }

    suspend fun movePart(partId: Long, up: Boolean) {
        val bookId = downloads.get(partId)?.bookId ?: return
        val moved = db.withTransaction<Boolean> {
            val parts = downloads.bookParts(bookId).toMutableList()
            val index = parts.indexOfFirst { it.id == partId }
            val target = if (up) index - 1 else index + 1
            if (index < 0 || target !in parts.indices) {
                false
            } else {
                val part = parts.removeAt(index)
                parts.add(target, part)
                writePositions(parts)
                true
            }
        }
        if (moved) renumberBook(bookId)
    }

    suspend fun renamePart(partId: Long, displayName: String) {
        val part = downloads.get(partId) ?: return
        val clean = displayName.trim()
        if (clean.isEmpty()) return
        downloads.updateDisplayName(partId, clean)
        part.bookId?.let { renumberBook(it) }
    }

    suspend fun deletePart(partId: Long, deleteFile: Boolean = true) {
        val part = downloads.get(partId) ?: return
        if (part.status == DownloadStatus.QUEUED || part.status == DownloadStatus.RUNNING) cancel(partId)
        if (deleteFile) {
            renumberMutex.withLock {
                val fresh = downloads.get(partId)
                val outputUri = fresh?.outputUri
                if (fresh != null && fresh.status == DownloadStatus.DONE && outputUri != null) {
                    withContext(Dispatchers.IO) { storage.deleteFile(outputUri) }
                }
            }
        }
        val bookId = part.bookId
        db.withTransaction<Unit> {
            downloads.delete(partId)
            if (bookId != null) writePositions(downloads.bookParts(bookId))
        }
        if (bookId != null) renumberBook(bookId)
    }

    suspend fun queueBook(bookId: Long): Int = queueParts(bookId) { true }

    suspend fun retryFailed(bookId: Long): Int =
        queueParts(bookId) { it.status == DownloadStatus.FAILED }

    suspend fun retry(downloadId: Long) {
        val rows = downloads.setQueued(downloadId, System.currentTimeMillis())
        if (rows > 0) scheduler.enqueue()
    }

    suspend fun cancel(downloadId: Long) {
        val rows = downloads.cancelActive(downloadId)
        if (rows > 0) ytDlp.cancel(downloadId)
    }

    suspend fun queueMusic(items: List<MusicDraft>, subfolder: String?): Int {
        val folder = subfolder?.trim()?.takeIf { it.isNotEmpty() }
        return insertQueued(items) { item, now ->
            DownloadEntity(
                kind = DownloadKind.MUSIC,
                url = item.url,
                sourceTitle = item.sourceTitle,
                displayName = item.displayName.trim().ifEmpty { Naming.FALLBACK_NAME },
                artist = item.artist?.trim()?.takeIf { it.isNotEmpty() },
                subfolder = folder,
                status = DownloadStatus.QUEUED,
                queuedAt = now,
                createdAt = now,
            )
        }
    }

    suspend fun queueVideo(items: List<VideoDraft>, quality: String): Int =
        insertQueued(items) { item, now ->
            DownloadEntity(
                kind = DownloadKind.VIDEO,
                url = item.url,
                sourceTitle = item.sourceTitle,
                displayName = item.displayName.trim().ifEmpty { Naming.FALLBACK_NAME },
                videoQuality = quality,
                status = DownloadStatus.QUEUED,
                queuedAt = now,
                createdAt = now,
            )
        }

    suspend fun removeFromList(downloadId: Long) {
        cancel(downloadId)
        downloads.delete(downloadId)
    }

    suspend fun recoverInterrupted() {
        if (downloads.countActive() > 0) scheduler.enqueue()
    }

    private suspend fun queueParts(bookId: Long, filter: (DownloadEntity) -> Boolean): Int {
        val now = System.currentTimeMillis()
        val queued = db.withTransaction<Int> {
            var count = 0
            for (part in downloads.bookParts(bookId)) {
                if (filter(part) && downloads.setQueued(part.id, now + count) > 0) count++
            }
            count
        }
        if (queued > 0) scheduler.enqueue()
        return queued
    }

    private suspend fun <T> insertQueued(items: List<T>, toRow: (T, Long) -> DownloadEntity): Int {
        if (items.isEmpty()) return 0
        val now = System.currentTimeMillis()
        downloads.insertAll(items.mapIndexed { index, item -> toRow(item, now + index) })
        scheduler.enqueue()
        return items.size
    }

    private suspend fun writePositions(parts: List<DownloadEntity>) {
        parts.forEachIndexed { index, part ->
            if (part.position != index + 1) downloads.updatePosition(part.id, index + 1)
        }
    }

    private suspend fun renumberBook(bookId: Long) = renumberMutex.withLock { renumberBookLocked(bookId) }

    // Caller must hold renumberMutex. Renames and the DB update must not be torn apart by cancellation.
    internal suspend fun renumberBookLocked(bookId: Long) {
        withContext(NonCancellable + Dispatchers.IO) {
            val book = books.get(bookId) ?: return@withContext
            val parts = downloads.bookParts(bookId)
            val done = parts.filter { it.status == DownloadStatus.DONE && it.outputFileName != null }
            val current = done.mapNotNull { part -> part.outputFileName?.let { part.id to it } }
            val desired = done.map { it.id to Naming.partFileName(it.position, it.displayName, parts.size) }
            val plan = Naming.planRenames(current, desired)
            if (plan.isEmpty()) return@withContext
            val renamed = try {
                storage.applyRenames(book.folderName, plan)
            } catch (e: Exception) {
                return@withContext
            }
            for ((id, file) in renamed) downloads.updateOutput(id, file.uri, file.name)
        }
    }
}
