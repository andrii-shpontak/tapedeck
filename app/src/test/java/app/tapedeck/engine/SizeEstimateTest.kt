package app.tapedeck.engine

import app.tapedeck.data.VideoFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SizeEstimateTest {
    private val audioOpus = ProbeFormat(null, "webm", "none", "opus", 3_000_000L, 130.0)
    private val audioM4a = ProbeFormat(null, "m4a", "none", "mp4a", 2_000_000L, 128.0)
    private val audioLow = ProbeFormat(null, "webm", "none", "opus", 1_000_000L, 50.0)
    private val video1080Mp4 = ProbeFormat(1080, "mp4", "avc1", "none", 40_000_000L, 4000.0)
    private val video1080Webm = ProbeFormat(1080, "webm", "vp9", "none", 30_000_000L, 3000.0)
    private val video720Mp4 = ProbeFormat(720, "mp4", "avc1", "none", 20_000_000L, 2000.0)
    private val video720Webm = ProbeFormat(720, "webm", "vp9", "none", 15_000_000L, 1500.0)
    private val formats = listOf(audioLow, audioOpus, audioM4a, video1080Mp4, video1080Webm, video720Mp4, video720Webm)

    private fun bytes(format: VideoFormat, quality: String, list: List<ProbeFormat> = formats, duration: Long? = 100) =
        SizeEstimate.bytes(list, duration, format, quality)

    @Test
    fun mp4BestAddsBestVideoAndBestAudio() {
        assertEquals(40_000_000L + 3_000_000L, bytes(VideoFormat.MP4, "best"))
    }

    @Test
    fun mp4QualityLimitsHeight() {
        assertEquals(20_000_000L + 3_000_000L, bytes(VideoFormat.MP4, "720"))
    }

    @Test
    fun webmPrefersWebmStreams() {
        assertEquals(30_000_000L + 3_000_000L, bytes(VideoFormat.WEBM, "best"))
        assertEquals(15_000_000L + 3_000_000L, bytes(VideoFormat.WEBM, "720"))
    }

    @Test
    fun webmFallsBackToAnyStreamWhenNoWebmExists() {
        val mp4Only = listOf(audioM4a, video1080Mp4)
        assertEquals(40_000_000L + 2_000_000L, bytes(VideoFormat.WEBM, "best", mp4Only))
    }

    @Test
    fun audioOnlyFormatsIgnoreVideoAndQuality() {
        assertEquals(3_000_000L, bytes(VideoFormat.MP3, "best"))
        assertEquals(3_000_000L, bytes(VideoFormat.MP3, "360"))
        assertEquals(2_000_000L, bytes(VideoFormat.M4A, "best"))
    }

    @Test
    fun m4aFallsBackToBestAudioWhenNoM4aExists() {
        assertEquals(3_000_000L, bytes(VideoFormat.M4A, "best", listOf(audioLow, audioOpus)))
    }

    @Test
    fun combinedStreamNeedsNoSeparateAudio() {
        val combined = ProbeFormat(360, "mp4", "avc1", "mp4a", 9_000_000L, 700.0)
        assertEquals(9_000_000L, bytes(VideoFormat.MP4, "best", listOf(combined)))
    }

    @Test
    fun unknownVideoSizeGivesNull() {
        val unknown = video1080Mp4.copy(sizeBytes = null, tbr = null)
        assertNull(bytes(VideoFormat.MP4, "best", listOf(unknown, audioOpus)))
    }

    @Test
    fun unknownAudioSizeGivesNullForVideoAndAudioFormats() {
        val unknownAudio = audioOpus.copy(sizeBytes = null, tbr = null)
        assertNull(bytes(VideoFormat.MP4, "best", listOf(video1080Mp4, unknownAudio)))
        assertNull(bytes(VideoFormat.MP3, "best", listOf(unknownAudio)))
    }

    @Test
    fun missingSeparateAudioGivesNull() {
        assertNull(bytes(VideoFormat.MP4, "best", listOf(video1080Mp4)))
    }

    @Test
    fun noMatchingHeightGivesNull() {
        assertNull(bytes(VideoFormat.MP4, "360", listOf(video1080Mp4, audioOpus)))
    }

    @Test
    fun noAudioOnlyStreamGivesNullForAudioFormats() {
        assertNull(bytes(VideoFormat.MP3, "best", listOf(video1080Mp4)))
    }

    @Test
    fun bitrateAndDurationFillInMissingSize() {
        val noSize = audioOpus.copy(sizeBytes = null, tbr = 128.0)
        assertEquals(128_000L * 100 / 8, bytes(VideoFormat.MP3, "best", listOf(noSize), duration = 100))
        assertNull(bytes(VideoFormat.MP3, "best", listOf(noSize), duration = null))
    }
}
