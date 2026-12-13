package app.tapedeck.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FfmpegProgressTest {
    @Test
    fun parsesDurationFromHeader() {
        assertEquals(
            3725.5,
            FfmpegOutput.parseDurationSeconds("  Duration: 01:02:05.50, start: 0.000000, bitrate: 129 kb/s") ?: Double.NaN,
            0.0001,
        )
        assertEquals(59.0, FfmpegOutput.parseDurationSeconds("Duration: 00:00:59, start: 0") ?: Double.NaN, 0.0001)
    }

    @Test
    fun unknownDurationIsNull() {
        assertNull(FfmpegOutput.parseDurationSeconds("  Duration: N/A, start: 0.000000, bitrate: N/A"))
        assertNull(FfmpegOutput.parseDurationSeconds("Stream #0:0: Audio: opus"))
        assertNull(FfmpegOutput.parseDurationSeconds(""))
    }

    @Test
    fun descriptionLineWithDurationTextIsNotTheHeader() {
        val parser = FfmpegProgressParser()
        parser.onStderrLine("    comment         : Intro Duration: 1:30:00 of talks")
        parser.onStderrLine("  Duration: 00:00:10.00, start: 0.0")
        assertEquals(10f, parser.percentFor("out_time_us=1000000") ?: Float.NaN, 0.001f)
        assertNull(FfmpegOutput.parseDurationSeconds("Chapter Duration: 1:30:00, ok"))
        assertNull(FfmpegOutput.parseDurationSeconds("  Duration: 00:01:00.00 no comma"))
    }

    @Test
    fun parsesOutTimeInMicroseconds() {
        assertEquals(12.5, FfmpegOutput.parseOutTimeSeconds("out_time_us=12500000") ?: Double.NaN, 0.0001)
        assertEquals(12.5, FfmpegOutput.parseOutTimeSeconds("out_time_ms=12500000") ?: Double.NaN, 0.0001)
        assertEquals(0.0, FfmpegOutput.parseOutTimeSeconds("out_time_us=0") ?: Double.NaN, 0.0001)
    }

    @Test
    fun garbageAndPartialLinesAreIgnored() {
        assertNull(FfmpegOutput.parseOutTimeSeconds("out_time_us=N/A"))
        assertNull(FfmpegOutput.parseOutTimeSeconds("out_time_us=-9223372036854775807"))
        assertNull(FfmpegOutput.parseOutTimeSeconds("out_time_us="))
        assertNull(FfmpegOutput.parseOutTimeSeconds("out_time_us=12x"))
        assertNull(FfmpegOutput.parseOutTimeSeconds("out_time=00:00:12.500000"))
        assertNull(FfmpegOutput.parseOutTimeSeconds("progress=continue"))
        assertNull(FfmpegOutput.parseOutTimeSeconds("out_time_u"))
        assertNull(FfmpegOutput.parseOutTimeSeconds(""))
    }

    @Test
    fun percentNeedsDurationFirst() {
        val parser = FfmpegProgressParser()
        assertNull(parser.percentFor("out_time_us=1000000"))
        parser.onStderrLine("  Duration: 00:00:10.00, start: 0.0")
        assertEquals(10f, parser.percentFor("out_time_us=1000000") ?: Float.NaN, 0.001f)
        assertNull(parser.percentFor("total_size=1234"))
    }

    @Test
    fun firstDurationWinsAndPercentIsClamped() {
        val parser = FfmpegProgressParser()
        parser.onStderrLine("Duration: 00:00:10.00,")
        parser.onStderrLine("Duration: 00:01:00.00,")
        assertEquals(100f, parser.percentFor("out_time_us=25000000") ?: Float.NaN, 0.001f)
    }

    @Test
    fun knownTotalIsUsedWithoutStderr() {
        val parser = FfmpegProgressParser(totalSeconds = 200.0)
        assertEquals(50f, parser.percentFor("out_time_us=100000000") ?: Float.NaN, 0.001f)
    }

    @Test
    fun zeroDurationIsRejected() {
        val parser = FfmpegProgressParser()
        parser.onStderrLine("Duration: 00:00:00.00,")
        assertNull(parser.percentFor("out_time_us=1000000"))
    }
}
