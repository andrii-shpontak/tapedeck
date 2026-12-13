package app.tapedeck.engine

import android.content.Context
import app.tapedeck.data.DownloadStage
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface DownloadOutcome {
    data class Success(val file: File) : DownloadOutcome
    data class Failed(val message: String) : DownloadOutcome
    data object Cancelled : DownloadOutcome
}

sealed interface UpdateResult {
    data class Updated(val version: String?) : UpdateResult
    data object UpToDate : UpdateResult
    data class Failed(val message: String) : UpdateResult
}

class YtDlp(
    private val context: Context,
    private val engineReady: Deferred<Unit>,
    private val appScope: CoroutineScope,
    private val hasRunningDownloads: suspend () -> Boolean,
) {
    private val ffmpeg = FfmpegRunner(context)

    suspend fun probe(url: String, processId: String): ProbeResult = withContext(Dispatchers.IO) {
        val engineError = awaitEngine()
        if (engineError != null) {
            return@withContext ProbeResult.Failure(MSG_ENGINE, engineError)
        }
        try {
            val response = YoutubeDL.execute(buildRequest(url, YtDlpArgs.probe()), processId, false, null)
            ProbeParser.parse(response.out)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ProbeParser.failure(e.message.orEmpty())
        }
    }

    suspend fun download(
        url: String,
        args: List<Arg>,
        outDir: File,
        processId: String,
        reportPostProcessing: Boolean,
        onProgress: (DownloadStage, Float, Long?) -> Unit,
    ): DownloadOutcome = coroutineScope {
        ffmpeg.clearCancelled(processId)
        val job = async(Dispatchers.IO) { runDownload(url, args, outDir, processId, reportPostProcessing, onProgress) }
        try {
            job.await()
        } catch (e: CancellationException) {
            YoutubeDL.destroyProcessById(processId)
            throw e
        }
    }

    suspend fun transcodeToMp3(
        input: File,
        output: File,
        tags: AudioTags?,
        processId: String,
        onProgress: (percent: Float, etaSeconds: Long?) -> Unit,
    ): DownloadOutcome {
        val engineError = awaitEngine()
        if (engineError != null) return DownloadOutcome.Failed("$MSG_ENGINE: $engineError".take(MAX_ERROR_LENGTH))
        return ffmpeg.transcodeToMp3(input, output, tags, processId, onProgress)
    }

    suspend fun cancel(downloadId: Long): Boolean = withContext(Dispatchers.IO) {
        val id = processId(downloadId)
        ffmpeg.destroy(id) or YoutubeDL.destroyProcessById(id)
    }

    fun cancelProcess(processId: String) {
        appScope.launch(Dispatchers.IO) { YoutubeDL.destroyProcessById(processId) }
    }

    suspend fun version(): String? = withContext(Dispatchers.IO) {
        listOf(YoutubeDL.versionName(context), YoutubeDL.version(context))
            .firstOrNull { !it.isNullOrBlank() }
            ?: queryVersion()
    }

    suspend fun update(): UpdateResult = withContext(Dispatchers.IO) {
        if (hasRunningDownloads()) {
            return@withContext UpdateResult.Failed(MSG_UPDATE_BLOCKED)
        }
        val engineError = awaitEngine()
        if (engineError != null) {
            return@withContext UpdateResult.Failed(engineError)
        }
        try {
            when (YoutubeDL.updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE)) {
                YoutubeDL.UpdateStatus.DONE ->
                    UpdateResult.Updated(YoutubeDL.versionName(context) ?: YoutubeDL.version(context))
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> UpdateResult.UpToDate
                null -> UpdateResult.Failed(MSG_UNKNOWN)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            UpdateResult.Failed(extractErrorLine(e.message.orEmpty()) ?: MSG_UNKNOWN)
        }
    }

    private suspend fun queryVersion(): String? {
        if (awaitEngine() != null) return null
        return try {
            val request = YoutubeDLRequest(emptyList<String>()).addOption("--version")
            YoutubeDL.execute(request, null, false, null).out.trim().ifEmpty { null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun awaitEngine(): String? = try {
        engineReady.await()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: MSG_UNKNOWN
    }

    private fun buildRequest(url: String, args: List<Arg>): YoutubeDLRequest {
        val request = YoutubeDLRequest(url)
        for (arg in args) {
            val value = arg.value
            if (value == null) request.addOption(arg.option) else request.addOption(arg.option, value)
        }
        return request
    }

    private fun runDownload(
        url: String,
        args: List<Arg>,
        outDir: File,
        processId: String,
        reportPostProcessing: Boolean,
        onProgress: (DownloadStage, Float, Long?) -> Unit,
    ): DownloadOutcome = try {
        var postProcessing = false
        YoutubeDL.execute(buildRequest(url, args), processId, false) { progress, eta, line ->
            if (reportPostProcessing && !postProcessing && YtDlpOutput.isPostProcessing(line)) postProcessing = true
            if (postProcessing) {
                onProgress(DownloadStage.PROCESSING, 0f, null)
            } else if (progress >= 0f) {
                onProgress(DownloadStage.DOWNLOADING, progress, if (eta >= 0) eta else null)
            }
        }
        val file = outDir.listFiles().orEmpty()
            .filter { it.isFile && IGNORED_SUFFIXES.none { suffix -> it.name.endsWith(suffix) } }
            .maxByOrNull { it.length() }
        if (file != null) DownloadOutcome.Success(file) else DownloadOutcome.Failed(MSG_NO_FILE)
    } catch (e: YoutubeDL.CanceledException) {
        DownloadOutcome.Cancelled
    } catch (e: InterruptedException) {
        DownloadOutcome.Cancelled
    } catch (e: Exception) {
        DownloadOutcome.Failed(extractErrorLine(e.message.orEmpty()) ?: MSG_UNKNOWN)
    }

    companion object {
        const val MSG_ENGINE = "Рушій yt-dlp не запустився"
        const val MSG_UNKNOWN = "Невідома помилка"
        const val MSG_UPDATE_BLOCKED = "Зачекайте, поки завершаться завантаження"
        const val MSG_NO_FILE = "yt-dlp не створив файл"
        private val IGNORED_SUFFIXES = listOf(".part", ".ytdl", ".temp")

        fun processId(downloadId: Long): String = "dl-$downloadId"
    }
}
