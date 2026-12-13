package app.tapedeck.work

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.SystemClock
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import app.tapedeck.TapedeckApp
import app.tapedeck.R
import app.tapedeck.data.AudioFormat
import app.tapedeck.data.BookDao
import app.tapedeck.data.DownloadDao
import app.tapedeck.data.DownloadEntity
import app.tapedeck.data.DownloadKind
import app.tapedeck.data.DownloadStage
import app.tapedeck.data.DownloadStatus
import app.tapedeck.data.VideoFormat
import app.tapedeck.engine.Arg
import app.tapedeck.engine.AudioTags
import app.tapedeck.engine.DownloadOutcome
import app.tapedeck.engine.StageProgress
import app.tapedeck.engine.VideoPresets
import app.tapedeck.engine.YtDlp
import app.tapedeck.engine.YtDlpArgs
import app.tapedeck.storage.Naming
import app.tapedeck.storage.StorageException
import app.tapedeck.storage.StoredFile
import app.tapedeck.ui.common.stageText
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

    private data class StageUpdate(val stage: DownloadStage, val percent: Float?, val eta: Long?)

    private class Plan(val args: List<Arg>, val audioFormat: AudioFormat?, val tags: AudioTags?) {
        val transcodeToMp3: Boolean get() = audioFormat == AudioFormat.MP3
    }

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
            val plan = planFor(books, item, template)
            if (plan == null) {
                downloads.markFailed(item.id, "Книгу не знайдено")
                return
            }
            coroutineScope {
                val updates = Channel<StageUpdate>(Channel.CONFLATED)
                val collector = launch { collectUpdates(downloads, item, plan, updates) }
                try {
                    val report: (StageUpdate) -> Unit = { updates.trySend(it) }
                    when (val outcome = downloadAndConvert(app, downloads, item, plan, outDir, report)) {
                        is DownloadOutcome.Success -> finish(app, downloads, books, item, outcome.file, report)
                        is DownloadOutcome.Failed -> downloads.markFailed(item.id, outcome.message.take(500))
                        DownloadOutcome.Cancelled -> downloads.markCancelledIfRunning(item.id)
                    }
                } finally {
                    updates.close()
                    collector.join()
                }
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

    private suspend fun collectUpdates(
        downloads: DownloadDao,
        item: DownloadEntity,
        plan: Plan,
        updates: Channel<StageUpdate>,
    ) {
        var lastNotified = 0L
        var lastWritten = 0L
        var lastStage: DownloadStage? = null
        var unwritten: StageUpdate? = null
        for (update in updates) {
            val now = SystemClock.elapsedRealtime()
            val stageChanged = update.stage != lastStage
            if (stageChanged || now - lastWritten >= PROGRESS_WRITE_INTERVAL_MS) {
                lastWritten = now
                lastStage = update.stage
                unwritten = null
                downloads.updateStage(item.id, update.stage, update.percent ?: StageProgress.UNKNOWN_PROGRESS, update.eta)
            } else {
                unwritten = update
            }
            if (stageChanged || now - lastNotified >= NOTIFY_INTERVAL_MS) {
                lastNotified = now
                val line = StageProgress.line(update.stage, plan.audioFormat, update.percent ?: StageProgress.UNKNOWN_PROGRESS, update.eta)
                updateForeground(applicationContext.resources.stageText(line, withEta = false), line.percent)
            }
        }
        unwritten?.let { downloads.updateStage(item.id, it.stage, it.percent ?: StageProgress.UNKNOWN_PROGRESS, it.eta) }
    }

    private suspend fun downloadAndConvert(
        app: TapedeckApp,
        downloads: DownloadDao,
        item: DownloadEntity,
        plan: Plan,
        outDir: File,
        report: (StageUpdate) -> Unit,
    ): DownloadOutcome {
        val processId = YtDlp.processId(item.id)
        report(StageUpdate(DownloadStage.DOWNLOADING, 0f, null))
        val downloaded = app.ytDlp.download(item.url, plan.args, outDir, processId, !plan.transcodeToMp3) { stage, percent, eta ->
            report(StageUpdate(stage, percent, eta))
        }
        if (downloaded !is DownloadOutcome.Success || !plan.transcodeToMp3) return downloaded
        // A cancel between the two processes leaves nothing to kill, so the row is checked before FFmpeg starts.
        if (downloads.get(item.id)?.status != DownloadStatus.RUNNING) return DownloadOutcome.Cancelled
        report(StageUpdate(DownloadStage.PROCESSING, null, null))
        val output = File(outDir, TRANSCODE_OUTPUT)
        val converted = app.ytDlp.transcodeToMp3(downloaded.file, output, plan.tags, processId) { percent, eta ->
            report(StageUpdate(DownloadStage.PROCESSING, percent, eta))
        }
        if (converted is DownloadOutcome.Success) downloaded.file.delete()
        return converted
    }

    private suspend fun finish(
        app: TapedeckApp,
        downloads: DownloadDao,
        books: BookDao,
        item: DownloadEntity,
        file: File,
        report: (StageUpdate) -> Unit,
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
                    if (storeAndMarkDone(app, downloads, fresh, target, file, report)) {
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
                storeAndMarkDone(app, downloads, fresh, target, file, report)
            }
        }
    }

    private suspend fun storeAndMarkDone(
        app: TapedeckApp,
        downloads: DownloadDao,
        item: DownloadEntity,
        target: Target,
        file: File,
        report: (StageUpdate) -> Unit,
    ): Boolean {
        report(StageUpdate(DownloadStage.SAVING, 0f, null))
        val stored: StoredFile = try {
            withContext(Dispatchers.IO) {
                val dir = app.storage.ensureDir(target.dir)
                app.storage.store(dir, file, target.fileName, target.overwrite) { percent ->
                    report(StageUpdate(DownloadStage.SAVING, percent, null))
                }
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

    private suspend fun planFor(books: BookDao, item: DownloadEntity, template: String): Plan? =
        when (item.kind) {
            DownloadKind.BOOK_PART -> {
                val book = item.bookId?.let { books.get(it) }
                if (book == null) {
                    null
                } else {
                    val format = item.audioFormat ?: AudioFormat.MP3
                    Plan(
                        args = YtDlpArgs.bookPart(template, item.displayName, book.name, book.author, item.position, format),
                        audioFormat = format,
                        tags = YtDlpArgs.bookTags(item.displayName, book.name, book.author, item.position),
                    )
                }
            }
            DownloadKind.MUSIC -> {
                val format = item.audioFormat ?: AudioFormat.MP3
                Plan(
                    args = YtDlpArgs.music(template, item.displayName, item.artist, format),
                    audioFormat = format,
                    tags = YtDlpArgs.musicTags(item.displayName, item.artist),
                )
            }
            DownloadKind.VIDEO -> {
                val videoFormat = item.videoFormat ?: VideoFormat.MP4
                Plan(
                    args = YtDlpArgs.video(template, videoFormat, item.videoQuality ?: VideoPresets.BEST),
                    audioFormat = item.audioFormat ?: videoFormat.audioFormat,
                    tags = null,
                )
            }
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
                val fileName = Naming.partFileName(
                    item.position,
                    item.displayName,
                    downloads.partCount(book.id),
                    audioExtension(item),
                )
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
                fileName = Naming.fileName(item.displayName, audioExtension(item)),
                overwrite = false,
            )
        }
        DownloadKind.VIDEO -> Target(
            dir = listOf(Naming.VIDEO_DIR),
            fileName = Naming.fileName(
                item.displayName,
                // The transcoded file keeps a .part name, so audio-only rows take the extension from their format.
                item.audioFormat?.extension ?: file.extension.lowercase().ifEmpty { fallbackExtension(item) },
            ),
            overwrite = false,
        )
    }

    private fun audioExtension(item: DownloadEntity): String = (item.audioFormat ?: AudioFormat.MP3).extension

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
        const val TRANSCODE_OUTPUT = "audio.mp3.part"
    }
}
