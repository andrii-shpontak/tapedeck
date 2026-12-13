package app.tapedeck.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class FileTypesTest {
    @Test
    fun knownExtensionsMapToMimeTypes() {
        assertEquals("audio/mpeg", FileTypes.mimeFor("01 - Розділ.mp3"))
        assertEquals("audio/mp4", FileTypes.mimeFor("track.m4a"))
        assertEquals("video/mp4", FileTypes.mimeFor("clip.MP4"))
        assertEquals("video/webm", FileTypes.mimeFor("clip.webm"))
    }

    @Test
    fun unknownOrMissingExtensionFallsBack() {
        assertEquals(FileTypes.FALLBACK_MIME, FileTypes.mimeFor("noextension"))
        assertEquals(FileTypes.FALLBACK_MIME, FileTypes.mimeFor("archive.zip"))
    }
}
