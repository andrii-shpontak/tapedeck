package app.tapedeck.engine

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

// Mirrors how youtubedl-android 0.18.1 launches its bundled FFmpeg: the binary is libffmpeg.so in the native
// library directory and its shared libraries live in the unpacked python/ffmpeg/aria2c package directories.
class FfmpegRunner(private val context: Context) {
    private val processes = ConcurrentHashMap<String, Process>()

    // A cancel can arrive before the process is registered; the id is remembered so run() still stops.
    private val cancelled: MutableSet<String> = ConcurrentHashMap.newKeySet()

    suspend fun transcodeToMp3(
        input: File,
        output: File,
        tags: AudioTags?,
        processId: String,
        onProgress: (percent: Float, etaSeconds: Long?) -> Unit,
    ): DownloadOutcome = coroutineScope {
        val job = async(Dispatchers.IO) { run(input, output, tags, processId, onProgress) }
        try {
            job.await()
        } catch (e: CancellationException) {
            destroy(processId)
            throw e
        }
    }

    // Called when an attempt starts so a cancel of an earlier attempt with the same id does not leak into it.
    fun clearCancelled(processId: String) {
        cancelled -= processId
    }

    fun destroy(processId: String): Boolean {
        cancelled += processId
        val process = processes.remove(processId) ?: return false
        process.destroyForcibly()
        return true
    }

    private fun run(
        input: File,
        output: File,
        tags: AudioTags?,
        processId: String,
        onProgress: (Float, Long?) -> Unit,
    ): DownloadOutcome {
        val binDir = File(context.applicationInfo.nativeLibraryDir)
        val packages = File(File(context.noBackupFilesDir, BASE_DIR), PACKAGES_DIR)
        val command = listOf(File(binDir, BINARY).absolutePath) + FfmpegArgs.mp3(input.absolutePath, output.absolutePath, tags)
        val builder = ProcessBuilder(command)
        builder.environment().apply {
            this["LD_LIBRARY_PATH"] = listOf("python", "ffmpeg", "aria2c")
                .joinToString(":") { File(File(packages, it), "usr/lib").absolutePath }
            this["PATH"] = System.getenv("PATH").orEmpty() + ":" + binDir.absolutePath
            this["TMPDIR"] = context.cacheDir.absolutePath
        }
        val process = try {
            builder.start()
        } catch (e: IOException) {
            return DownloadOutcome.Failed(MSG_START)
        }
        processes[processId] = process
        if (processId in cancelled) {
            processes.remove(processId)
            process.destroyForcibly()
            cancelled -= processId
            return DownloadOutcome.Cancelled
        }
        val parser = FfmpegProgressParser()
        val stderr = StringBuffer()
        val stderrReader = thread(name = "ffmpeg-stderr") {
            // Killing the process closes this stream mid-read; an uncaught IOException here would crash the app.
            try {
                process.errorStream.bufferedReader().forEachLine { line ->
                    parser.onStderrLine(line)
                    stderr.append(line).append('\n')
                }
            } catch (e: IOException) {
                return@thread
            }
        }
        val startedAt = System.nanoTime()
        val exitCode = try {
            process.inputStream.bufferedReader().forEachLine { line ->
                val percent = parser.percentFor(line) ?: return@forEachLine
                val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000
                onProgress(percent, StageProgress.transcodeEtaSeconds(elapsedMillis, percent))
            }
            process.waitFor()
        } catch (e: InterruptedException) {
            process.destroyForcibly()
            processes.remove(processId)
            return DownloadOutcome.Cancelled
        } catch (e: IOException) {
            process.waitFor()
        } finally {
            stderrReader.join(STDERR_JOIN_MS)
            cancelled -= processId
        }
        val wasKilled = processes.remove(processId) == null
        return when {
            exitCode == 0 && output.length() > 0 -> DownloadOutcome.Success(output)
            wasKilled -> DownloadOutcome.Cancelled
            else -> DownloadOutcome.Failed(extractErrorLine(stderr.toString()) ?: MSG_FAILED)
        }
    }

    companion object {
        const val MSG_START = "Не вдалося запустити FFmpeg"
        const val MSG_FAILED = "Не вдалося перекодувати в MP3"
        private const val BASE_DIR = "youtubedl-android"
        private const val PACKAGES_DIR = "packages"
        private const val BINARY = "libffmpeg.so"
        private const val STDERR_JOIN_MS = 2_000L
    }
}
