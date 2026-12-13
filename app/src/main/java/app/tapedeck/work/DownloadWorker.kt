package app.tapedeck.work

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.SystemClock
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import app.tapedeck.TapedeckApp
import app.tapedeck.R
import app.tapedeck.data.BookDao
import app.tapedeck.data.DownloadDao
import app.tapedeck.data.DownloadEntity
import app.tapedeck.data.DownloadKind
import app.tapedeck.data.DownloadStatus
import app.tapedeck.data.VideoFormat
import app.tapedeck.engine.Arg
import app.tapedeck.engine.DownloadOutcome
import app.tapedeck.engine.VideoPresets
import app.tapedeck.engine.YtDlp
import app.tapedeck.engine.YtDlpArgs
import app.tapedeck.storage.Naming
import app.tapedeck.storage.StorageException
import app.tapedeck.storage.StoredFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class DownloadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    private data class Progress(val percent: Float, val eta: Long?)

    private data class Target(val dir: List<String>, val fileName: String, val overwrite: Boolean)

    override suspend fun doWork(): Result {
        val app = applicationContext as? TapedeckApp ?: return Result.failure()
        Notifications.ensureChannel(applicationContext)
        updateForeground(applicationContext.getString(R.string.notification_waiting), null)

        val engineError = try {
            app.engineReady.await()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: YtDlp.MSG_ENGINE
        }

        val downloads = app.database.downloadDao()
        val books = app.database.bookDao()
        // Work is unique, so anything still RUNNING belongs to a dead process.
        downloads.resetRunning()
        withContext(Dispatchers.IO) { deleteOrphanedTempDirs(downloads.activeIds().toSet()) }
        while (true) {
            val item = downloads.nextQueued() ?: break
            if (downloads.markRunning(item.id) == 0) continue
            if (engineError != null) {
                downloads.markFailed(item.id, "${YtDlp.MSG_ENGINE}: $engineError".take(500))
                continue
            }
            processItem(app, downloads, books, item)
        }
        return Result.success()
    }

    private suspend fun processItem(
        app: TapedeckApp,
        downloads: DownloadDao,
        books: BookDao,
        item: DownloadEntity,
    ) {
        val outDir = File(applicationContext.cacheDir, "dl/${item.id}")
        outDir.mkdirs()
        var keepPartial = false
        try {
            val template = File(outDir, "%(id)s.%(ext)s").absolutePath
            val args = argsFor(books, item, template)
            if (args == null) {
                downloads.markFailed(item.id, "Книгу не знайдено")
                return
            }
            updateForeground(item.displayName, 0)
            val outcome = download(app, downloads, item, args, outDir)
            when (outcome) {
                is DownloadOutcome.Success -> finish(app, downloads, books, item, outcome.file)
                is DownloadOutcome.Failed -> downloads.markFailed(item.id, outcome.message.take(500))
                DownloadOutcome.Cancelled -> downloads.markCancelledIfRunning(item.id)
            }
        } catch (e: CancellationException) {
            // Interrupted by the system rather than the user: keep the partial file so yt-dlp can resume it.
            keepPartial = withContext(NonCancellable) { downloads.requeueRunning(item.id) } > 0
            throw e
        } catch (e: Exception) {
            downloads.markFailed(item.id, (e.message ?: YtDlp.MSG_UNKNOWN).take(500))
        } finally {
            if (!keepPartial) outDir.deleteRecursively()
        }
    }

    private fun deleteOrphanedTempDirs(activeIds: Set<Long>) {
        val root = File(applicationContext.cacheDir, "dl")
        for (dir in root.listFiles().orEmpty()) {
            val id = dir.name.toLongOrNull()
            if (id == null || id !in activeIds) dir.deleteRecursively()
        }
    }

    private suspend fun download(
        app: TapedeckApp,
        downloads: DownloadDao,
        item: DownloadEntity,
        args: List<Arg>,
        outDir: File,
    ): DownloadOutcome = coroutineScope {
        val updates = Channel<Progress>(Channel.CONFLATED)
        val collector = launch {
            var lastNotified = 0L
            var lastWritten = 0L
            var unwritten: Progress? = null
            for (update in updates) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastWritten >= PROGRESS_WRITE_INTERVAL_MS) {
                    lastWritten = now
                    unwritten = null
                    downloads.updateProgress(item.id, update.percent, update.eta)
                } else {
                    unwritten = update
                }
                if (now - lastNotified >= NOTIFY_INTERVAL_MS) {
                    lastNotified = now
                    updateForeground(item.displayName, update.percent.toInt())
                }
            }
            unwritten?.let { downloads.updateProgress(item.id, it.percent, it.eta) }
        }
        try {
            app.ytDlp.download(item.url, args, outDir, YtDlp.processId(item.id)) { percent, eta ->
                updates.trySend(Progress(percent, eta))
            }
        } finally {
            updates.close()
            collector.join()
        }
    }

    private suspend fun finish(
        app: TapedeckApp,
        downloads: DownloadDao,
        books: BookDao,
        item: DownloadEntity,
        file: File,
    ) {
        // A cancellation between the copy and the DB update would leave an orphan file or a stuck row.
        withContext(NonCancellable) {
            if (item.kind == DownloadKind.BOOK_PART && item.bookId != null) {
                app.repository.renumberMutex.withLock {
                    // Re-read under the lock: a renumber or delete may have changed the row while we waited.
                    val fresh = downloads.get(item.id)
                    if (fresh == null || fresh.status != DownloadStatus.RUNNING) return@withLock
                    val bookId = fresh.bookId ?: return@withLock
                    val target = targetFor(downloads, books, fresh, file)
                    if (target == null) {
                        downloads.markFailed(item.id, "Книгу не знайдено")
                        return@withLock
                    }
                    if (storeAndMarkDone(app, downloads, fresh, target, file)) {
                        app.repository.renumberBookLocked(bookId)
                    }
                }
            } else {
                // The row may have been cancelled or deleted while yt-dlp was running.
                val fresh = downloads.get(item.id)
                if (fresh == null || fresh.status != DownloadStatus.RUNNING) return@withContext
                val target = targetFor(downloads, books, fresh, file)
                if (target == null) {
                    downloads.markFailed(item.id, "Теку для завантажень не знайдено")
                    return@withContext
                }
                storeAndMarkDone(app, downloads, fresh, target, file)
            }
        }
    }

    private suspend fun storeAndMarkDone(
        app: TapedeckApp,
        downloads: DownloadDao,
        item: DownloadEntity,
        target: Target,
        file: File,
    ): Boolean {
        val stored: StoredFile = try {
            withContext(Dispatchers.IO) {
                val dir = app.storage.ensureDir(target.dir)
                app.storage.store(dir, file, target.fileName, target.overwrite)
            }
        } catch (e: StorageException) {
            downloads.markFailed(item.id, e.message.orEmpty().take(500))
            return false
        }
        val markedDone = downloads.markDone(item.id, stored.uri, stored.name, file.length(), System.currentTimeMillis())
        if (markedDone == 0) {
            withContext(Dispatchers.IO) { app.storage.deleteFile(stored.uri) }
            return false
        }
        return true
    }

    private suspend fun argsFor(books: BookDao, item: DownloadEntity, template: String): List<Arg>? =
        when (item.kind) {
            DownloadKind.BOOK_PART -> {
                val book = item.bookId?.let { books.get(it) }
                if (book == null) {
                    null
                } else {
                    YtDlpArgs.bookPart(template, item.displayName, book.name, book.author, item.position)
                }
            }
            DownloadKind.MUSIC -> YtDlpArgs.music(template, item.displayName, item.artist)
            DownloadKind.VIDEO ->
                YtDlpArgs.video(template, item.videoFormat ?: VideoFormat.MP4, item.videoQuality ?: VideoPresets.BEST)
        }

    private suspend fun targetFor(
        downloads: DownloadDao,
        books: BookDao,
        item: DownloadEntity,
        file: File,
    ): Target? = when (item.kind) {
        DownloadKind.BOOK_PART -> {
            val book = item.bookId?.let { books.get(it) }
            if (book == null) {
                null
            } else {
                val fileName = Naming.partFileName(item.position, item.displayName, downloads.partCount(book.id))
                Target(
                    dir = listOf(Naming.AUDIOBOOKS_DIR, book.folderName),
                    fileName = fileName,
                    overwrite = fileName == item.outputFileName,
                )
            }
        }
        DownloadKind.MUSIC -> {
            val subfolder = item.subfolder?.takeIf { it.isNotBlank() }?.let { Naming.sanitizeFileName(it) }
            Target(
                dir = listOfNotNull(Naming.MUSIC_DIR, subfolder),
                fileName = Naming.fileName(item.displayName, "mp3"),
                overwrite = false,
            )
        }
        DownloadKind.VIDEO -> Target(
            dir = listOf(Naming.VIDEO_DIR),
            fileName = Naming.fileName(item.displayName, file.extension.lowercase().ifEmpty { fallbackExtension(item) }),
            overwrite = false,
        )
    }

    private fun fallbackExtension(item: DownloadEntity): String =
        (item.videoFormat ?: VideoFormat.MP4).name.lowercase()

    private suspend fun updateForeground(text: String, percent: Int?) {
        try {
            setForeground(
                ForegroundInfo(
                    Notifications.NOTIFICATION_ID,
                    Notifications.build(applicationContext, text, percent),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Android 12+ can refuse a foreground start from the background; the worker then runs as a plain job.
        }
    }

    private companion object {
        const val NOTIFY_INTERVAL_MS = 1000L
        const val PROGRESS_WRITE_INTERVAL_MS = 500L
    }
}
