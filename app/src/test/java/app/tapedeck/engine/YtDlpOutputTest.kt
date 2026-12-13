package app.tapedeck.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpOutputTest {
    @Test
    fun postProcessorLinesAreDetected() {
        assertTrue(YtDlpOutput.isPostProcessing("[ExtractAudio] Not converting audio /x/a.m4a; file is already in target format m4a"))
        assertTrue(YtDlpOutput.isPostProcessing("[Merger] Merging formats into \"/x/a.mp4\""))
        assertTrue(YtDlpOutput.isPostProcessing("[Metadata] Adding metadata to \"/x/a.m4a\""))
        assertTrue(YtDlpOutput.isPostProcessing("[VideoRemuxer] Remuxing video from webm to mp4"))
        assertTrue(YtDlpOutput.isPostProcessing("[FixupM4a] Correcting container of \"/x/a.m4a\""))
        assertTrue(YtDlpOutput.isPostProcessing("  [ffmpeg] Destination: /x/a.mp3"))
    }

    @Test
    fun downloadAndExtractorLinesAreNot() {
        assertFalse(YtDlpOutput.isPostProcessing("[download]  42.0% of 5.00MiB at 1.00MiB/s ETA 00:03"))
        assertFalse(YtDlpOutput.isPostProcessing("[youtube] abc: Downloading webpage"))
        assertFalse(YtDlpOutput.isPostProcessing("[info] abc: Downloading 1 format(s): 140"))
        assertFalse(YtDlpOutput.isPostProcessing("size=  1024kB time=00:01:00.00"))
        assertFalse(YtDlpOutput.isPostProcessing(""))
    }
}
