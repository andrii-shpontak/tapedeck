package app.tapedeck.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FfmpegArgsTest {
    private val tags = AudioTags("Розділ 1", "Кобзар", 3, "Шевченко", "Audiobook")

    @Test
    fun mp3ArgsTranscodeWithTagsAndMachineReadableProgress() {
        val args = FfmpegArgs.mp3("/in/a.webm", "/out/audio.mp3.part", tags)
        assertEquals(listOf("-progress", "pipe:1"), args.subList(args.indexOf("-progress"), args.indexOf("-progress") + 2))
        assertTrue(args.contains("-nostats"))
        assertTrue(args.contains("-nostdin"))
        assertEquals("/in/a.webm", args[args.indexOf("-i") + 1])
        assertEquals("libmp3lame", args[args.indexOf("-codec:a") + 1])
        assertEquals("0", args[args.indexOf("-q:a") + 1])
        assertEquals("3", args[args.indexOf("-id3v2_version") + 1])
        assertEquals("0:a:0", args[args.indexOf("-map") + 1])
        assertEquals(listOf("-f", "mp3", "/out/audio.mp3.part"), args.takeLast(3))
    }

    @Test
    fun tagsArePassedAsSeparateArgumentsWithoutShellQuoting() {
        val args = FfmpegArgs.mp3("in", "out", tags)
        val pairs = args.withIndex().filter { it.value == "-metadata" }.map { args[it.index + 1] }
        assertEquals(
            listOf("title=Розділ 1", "album=Кобзар", "track=3", "artist=Шевченко", "genre=Audiobook"),
            pairs,
        )
    }

    @Test
    fun noTagsMeansNoMetadataArguments() {
        assertFalse(FfmpegArgs.mp3("in", "out", null).contains("-metadata"))
    }

    @Test
    fun ytDlpFieldsQuoteForShlexButKeepTrackBare() {
        assertEquals(
            listOf("title='Розділ 1'", "album='Кобзар'", "track=3", "artist='Шевченко'", "genre='Audiobook'"),
            tags.ytDlpFields(),
        )
    }
}
