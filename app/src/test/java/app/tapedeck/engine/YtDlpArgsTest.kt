package app.tapedeck.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpArgsTest {
    private val template = "/cache/dl/5/%(id)s.%(ext)s"

    private fun List<Arg>.value(option: String): String? = firstOrNull { it.option == option }?.value

    private fun List<Arg>.has(option: String): Boolean = any { it.option == option }

    @Test
    fun bookPartArgs() {
        val args = YtDlpArgs.bookPart(template, "Розділ 1", "Кобзар", "Шевченко", 3)
        assertTrue(args.has("--no-mtime"))
        assertTrue(args.has("--no-playlist"))
        assertTrue(args.has("--newline"))
        assertEquals(template, args.value("-o"))
        assertTrue(args.has("-x"))
        assertEquals("mp3", args.value("--audio-format"))
        assertEquals("0", args.value("--audio-quality"))
        assertTrue(args.has("--embed-metadata"))
        assertEquals(
            "Metadata+ffmpeg_o:-metadata title='Розділ 1' -metadata album='Кобзар' -metadata track=3 " +
                "-metadata artist='Шевченко' -metadata genre='Audiobook'",
            args.value("--ppa"),
        )
    }

    @Test
    fun bookPartOmitsArtistWhenAuthorMissing() {
        val args = YtDlpArgs.bookPart(template, "A", "B", null, 1)
        assertFalse(args.value("--ppa").orEmpty().contains("artist"))
        val blank = YtDlpArgs.bookPart(template, "A", "B", "  ", 1)
        assertFalse(blank.value("--ppa").orEmpty().contains("artist"))
    }

    @Test
    fun bookPartQuotesApostrophes() {
        val args = YtDlpArgs.bookPart(template, "It's", "B", null, 1)
        assertTrue(args.value("--ppa").orEmpty().contains("title='It'\"'\"'s'"))
    }

    @Test
    fun musicSplitsArtistFromName() {
        val args = YtDlpArgs.music(template, "Океан Ельзи - Обійми", null)
        assertEquals(
            "Metadata+ffmpeg_o:-metadata title='Обійми' -metadata artist='Океан Ельзи'",
            args.value("--ppa"),
        )
        assertEquals("mp3", args.value("--audio-format"))
    }

    @Test
    fun musicWithoutArtistHasTitleOnly() {
        val args = YtDlpArgs.music(template, "Просто назва", null)
        assertEquals("Metadata+ffmpeg_o:-metadata title='Просто назва'", args.value("--ppa"))
    }

    @Test
    fun musicExplicitArtistWins() {
        val args = YtDlpArgs.music(template, "A - B", "Хтось")
        assertEquals(
            "Metadata+ffmpeg_o:-metadata title='A - B' -metadata artist='Хтось'",
            args.value("--ppa"),
        )
    }

    @Test
    fun musicExplicitArtistMatchingPrefixDropsItFromTitle() {
        val args = YtDlpArgs.music(template, "Океан Ельзи - Обійми", " океан ельзи ")
        assertEquals(
            "Metadata+ffmpeg_o:-metadata title='Обійми' -metadata artist='океан ельзи'",
            args.value("--ppa"),
        )
    }

    @Test
    fun videoPresetsUseFormatSelectors() {
        assertEquals("bv*+ba/b", YtDlpArgs.video(template, "best").value("-f"))
        assertEquals("bv*[height<=1080]+ba/b[height<=1080]", YtDlpArgs.video(template, "1080").value("-f"))
        assertEquals("bv*[height<=720]+ba/b[height<=720]", YtDlpArgs.video(template, "720").value("-f"))
        assertEquals("bv*[height<=480]+ba/b[height<=480]", YtDlpArgs.video(template, "480").value("-f"))
        assertEquals("bv*[height<=360]+ba/b[height<=360]", YtDlpArgs.video(template, "360").value("-f"))
        assertEquals("mp4", YtDlpArgs.video(template, "720").value("--merge-output-format"))
    }

    @Test
    fun unknownVideoPresetFallsBackToBest() {
        assertEquals("bv*+ba/b", YtDlpArgs.video(template, "weird").value("-f"))
    }

    @Test
    fun audioPresetExtractsMp3() {
        val args = YtDlpArgs.video(template, "audio")
        assertTrue(args.has("-x"))
        assertEquals("mp3", args.value("--audio-format"))
        assertFalse(args.has("-f"))
        assertFalse(args.has("--merge-output-format"))
        assertTrue(args.has("--no-playlist"))
    }

    @Test
    fun probeArgsAreFlatJson() {
        val args = YtDlpArgs.probe()
        assertTrue(args.has("--flat-playlist"))
        assertTrue(args.has("--dump-single-json"))
    }

    @Test
    fun availablePresetsRespectMaxHeight() {
        assertEquals(listOf("best", "720", "480", "360", "audio"), VideoPresets.availableKeys(720))
        assertEquals(listOf("best", "480", "360", "audio"), VideoPresets.availableKeys(600))
        assertEquals(listOf("best", "audio"), VideoPresets.availableKeys(240))
        assertEquals(listOf("best", "audio"), VideoPresets.availableKeys(0))
        assertEquals(listOf("best", "1080", "720", "480", "360", "audio"), VideoPresets.availableKeys(2160))
        assertEquals(listOf("best", "1080", "720", "480", "360", "audio"), VideoPresets.availableKeys(null))
    }
}
