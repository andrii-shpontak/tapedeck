package app.tapedeck.engine

import app.tapedeck.data.AudioFormat
import app.tapedeck.data.DownloadStage
import kotlin.math.roundToInt

sealed interface StageLine {
    val percent: Int?

    data class Downloading(override val percent: Int, val etaSeconds: Long?) : StageLine

    data class Transcoding(override val percent: Int?, val etaSeconds: Long?) : StageLine {
        val etaUnderMinute: Boolean get() = etaSeconds != null && etaSeconds < StageProgress.SECONDS_PER_MINUTE

        val etaMinutes: Int? get() = etaSeconds?.takeIf { it >= StageProgress.SECONDS_PER_MINUTE }?.let(StageProgress::approxMinutes)
    }

    data object Processing : StageLine {
        override val percent: Int? = null
    }

    data class Saving(override val percent: Int) : StageLine
}

sealed interface SegmentFill {
    data object Empty : SegmentFill

    data object Full : SegmentFill

    data class Partial(val fraction: Float) : SegmentFill

    data object Indeterminate : SegmentFill
}

object StageProgress {
    const val SEGMENT_COUNT = 3

    // Stored in the progress column while FFmpeg has not reported a percentage yet (duration unknown).
    const val UNKNOWN_PROGRESS = -1f

    fun line(stage: DownloadStage?, format: AudioFormat?, progress: Float, etaSeconds: Long?): StageLine {
        val percent = progress.toInt().coerceIn(0, 100)
        val eta = etaSeconds?.takeIf { it > 0 && percent < 100 }
        return when (stage) {
            DownloadStage.PROCESSING -> when {
                format != AudioFormat.MP3 -> StageLine.Processing
                progress < 0f -> StageLine.Transcoding(null, null)
                else -> StageLine.Transcoding(percent, eta)
            }
            DownloadStage.SAVING -> StageLine.Saving(percent)
            DownloadStage.DOWNLOADING, null -> StageLine.Downloading(percent, eta)
        }
    }

    fun segments(line: StageLine): List<SegmentFill> {
        val current = when (line) {
            is StageLine.Downloading -> 0
            is StageLine.Transcoding, StageLine.Processing -> 1
            is StageLine.Saving -> 2
        }
        val percent = line.percent
        return List(SEGMENT_COUNT) { index ->
            when {
                index < current -> SegmentFill.Full
                index > current -> SegmentFill.Empty
                percent == null -> SegmentFill.Indeterminate
                else -> SegmentFill.Partial(percent / 100f)
            }
        }
    }

    const val SECONDS_PER_MINUTE = 60L

    fun approxMinutes(seconds: Long): Int = maxOf(1, (seconds / 60.0).roundToInt())

    fun formatEta(seconds: Long): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

    // Too little elapsed time or progress makes the extrapolation swing wildly, so no estimate is given yet.
    fun transcodeEtaSeconds(elapsedMillis: Long, percent: Float): Long? {
        if (percent < MIN_ETA_PERCENT || elapsedMillis < MIN_ETA_ELAPSED_MS || percent >= 100f) return null
        return (elapsedMillis / 1000.0 * (100f - percent) / percent).roundToInt().toLong()
    }

    private const val MIN_ETA_PERCENT = 1f
    private const val MIN_ETA_ELAPSED_MS = 2_000L
}
