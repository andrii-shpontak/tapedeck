package app.tapedeck.engine

import app.tapedeck.data.AudioFormat
import app.tapedeck.data.DownloadStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StageProgressTest {
    @Test
    fun downloadingShowsPercentAndEta() {
        assertEquals(
            StageLine.Downloading(42, 80),
            StageProgress.line(DownloadStage.DOWNLOADING, AudioFormat.MP3, 42.7f, 80),
        )
        assertEquals("1:20", StageProgress.formatEta(80))
        assertEquals("0:05", StageProgress.formatEta(5))
    }

    @Test
    fun nullStageIsDownloading() {
        assertEquals(StageLine.Downloading(0, null), StageProgress.line(null, null, 0f, null))
    }

    @Test
    fun zeroEtaAtFullPercentIsNeverShown() {
        assertEquals(StageLine.Downloading(100, null), StageProgress.line(DownloadStage.DOWNLOADING, null, 100f, 0))
        assertEquals(StageLine.Downloading(100, null), StageProgress.line(DownloadStage.DOWNLOADING, null, 100f, 3))
        assertEquals(StageLine.Downloading(50, null), StageProgress.line(DownloadStage.DOWNLOADING, null, 50f, 0))
        assertEquals(StageLine.Downloading(50, null), StageProgress.line(DownloadStage.DOWNLOADING, null, 50f, -1))
    }

    @Test
    fun mp3ProcessingIsTranscodingWithApproximateMinutes() {
        assertEquals(
            StageLine.Transcoding(37, 240),
            StageProgress.line(DownloadStage.PROCESSING, AudioFormat.MP3, 37f, 240),
        )
        assertEquals(
            StageLine.Transcoding(90, 10),
            StageProgress.line(DownloadStage.PROCESSING, AudioFormat.MP3, 90f, 10),
        )
        assertEquals(
            StageLine.Transcoding(100, null),
            StageProgress.line(DownloadStage.PROCESSING, AudioFormat.MP3, 100f, 5),
        )
    }

    @Test
    fun unknownDurationGivesIndeterminateTranscoding() {
        val line = StageProgress.line(DownloadStage.PROCESSING, AudioFormat.MP3, StageProgress.UNKNOWN_PROGRESS, null)
        assertEquals(StageLine.Transcoding(null, null), line)
        assertNull(line.percent)
        assertEquals(
            listOf(SegmentFill.Full, SegmentFill.Indeterminate, SegmentFill.Empty),
            StageProgress.segments(line),
        )
    }

    @Test
    fun transcodeEtaUnderAMinuteIsFlaggedNotRoundedUp() {
        val short = StageLine.Transcoding(90, 10)
        assertEquals(true, short.etaUnderMinute)
        assertNull(short.etaMinutes)
        val boundary = StageLine.Transcoding(50, 59)
        assertEquals(true, boundary.etaUnderMinute)
        val minute = StageLine.Transcoding(50, 60)
        assertEquals(false, minute.etaUnderMinute)
        assertEquals(1, minute.etaMinutes)
        assertEquals(4, StageLine.Transcoding(37, 240).etaMinutes)
        assertEquals(false, StageLine.Transcoding(37, null).etaUnderMinute)
    }

    @Test
    fun otherProcessingIsIndeterminate() {
        assertEquals(StageLine.Processing, StageProgress.line(DownloadStage.PROCESSING, AudioFormat.M4A, 80f, 5))
        assertEquals(StageLine.Processing, StageProgress.line(DownloadStage.PROCESSING, null, 0f, null))
        assertNull(StageLine.Processing.percent)
    }

    @Test
    fun savingShowsPercentOnly() {
        assertEquals(StageLine.Saving(80), StageProgress.line(DownloadStage.SAVING, AudioFormat.MP3, 80f, 12))
    }

    @Test
    fun approxMinutesRoundsAndNeverShowsZero() {
        assertEquals(1, StageProgress.approxMinutes(5))
        assertEquals(1, StageProgress.approxMinutes(89))
        assertEquals(2, StageProgress.approxMinutes(90))
        assertEquals(4, StageProgress.approxMinutes(240))
    }

    @Test
    fun segmentsFollowTheStage() {
        assertEquals(
            listOf(SegmentFill.Partial(0.42f), SegmentFill.Empty, SegmentFill.Empty),
            StageProgress.segments(StageLine.Downloading(42, null)),
        )
        assertEquals(
            listOf(SegmentFill.Full, SegmentFill.Partial(0.37f), SegmentFill.Empty),
            StageProgress.segments(StageLine.Transcoding(37, 240)),
        )
        assertEquals(
            listOf(SegmentFill.Full, SegmentFill.Indeterminate, SegmentFill.Empty),
            StageProgress.segments(StageLine.Processing),
        )
        assertEquals(
            listOf(SegmentFill.Full, SegmentFill.Full, SegmentFill.Partial(0.8f)),
            StageProgress.segments(StageLine.Saving(80)),
        )
    }

    @Test
    fun transcodeEtaExtrapolatesFromElapsedTime() {
        assertEquals(60L, StageProgress.transcodeEtaSeconds(60_000, 50f))
        assertEquals(180L, StageProgress.transcodeEtaSeconds(60_000, 25f))
    }

    @Test
    fun transcodeEtaWaitsForEnoughSignal() {
        assertNull(StageProgress.transcodeEtaSeconds(1_000, 50f))
        assertNull(StageProgress.transcodeEtaSeconds(60_000, 0.5f))
        assertNull(StageProgress.transcodeEtaSeconds(60_000, 100f))
    }
}
