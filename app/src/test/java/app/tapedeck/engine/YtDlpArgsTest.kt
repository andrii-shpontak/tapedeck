package app.tapedeck.engine

import app.tapedeck.data.AudioFormat
import app.tapedeck.data.VideoFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpArgsTest {
    private val template = "/cache/dl/5/%(id)s.%(ext)s"

    private fun List<Arg>.value(option: String): String? = firstOrNull { it.option == option }?.value

    private fun List<Arg>.has(option: String): Boolean = any { it.option == option }

    @Test
    fun bookPartM4aRemuxesAndTagsInYtDlp() {
        val args = YtDlpArgs.bookPart(template, "Розділ 1", "Кобзар", "Шевченко", 3, AudioFormat.M4A)
        assertTrue(args.has("--no-mtime"))
        assertTrue(args.has("--no-playlist"))
        assertTrue(args.has("--newline"))
        assertEquals(template, args.value("-o"))
        assertEquals("bestaudio[ext=m4a]/bestaudio", args.value("-f"))
        assertTrue(args.has("-x"))
        assertEquals("m4a", args.value("--audio-format"))
        assertEquals("0", args.value("--audio-quality"))
        assertTrue(args.has("--embed-metadata"))
        assertEquals(
            "Metadata+ffmpeg_o:-metadata title='Розділ 1' -metadata album='Кобзар' -metadata track=3 " +
                "-metadata artist='Шевченко' -metadata genre='Audiobook'",
            args.value("--ppa"),
        )
    }

    @Test
    fun bookPartMp3OnlyDownloadsSoFfmpegCanConvert() {
        val args = YtDlpArgs.bookPart(template, "Розділ 1", "Кобзар", "Шевченко", 3, AudioFormat.MP3)
        assertEquals("bestaudio/best", args.value("-f"))
        assertFalse(args.has("-x"))
        assertFalse(args.has("--audio-format"))
        assertFalse(args.has("--ppa"))
        assertTrue(args.has("--embed-metadata"))
        assertEquals(template, args.value("-o"))
    }

    @Test
    fun bookTagsCarryEveryField() {
        val tags = YtDlpArgs.bookTags("Розділ 1", "Кобзар", "Шевченко", 3)
        assertEquals(
            listOf("title=Розділ 1", "album=Кобзар", "track=3", "artist=Шевченко", "genre=Audiobook"),
            tags.ffmpegFields(),
        )
    }

    @Test
    fun bookPartOmitsArtistWhenAuthorMissing() {
        val args = YtDlpArgs.bookPart(template, "A", "B", null, 1, AudioFormat.M4A)
        assertFalse(args.value("--ppa").orEmpty().contains("artist"))
        val blank = YtDlpArgs.bookPart(template, "A", "B", "  ", 1, AudioFormat.M4A)
        assertFalse(blank.value("--ppa").orEmpty().contains("artist"))
        assertFalse(YtDlpArgs.bookTags("A", "B", "  ", 1).ffmpegFields().any { it.startsWith("artist") })
    }

    @Test
    fun bookPartQuotesApostrophes() {
        val args = YtDlpArgs.bookPart(template, "It's", "B", null, 1, AudioFormat.M4A)
        assertTrue(args.value("--ppa").orEmpty().contains("title='It'\"'\"'s'"))
        assertEquals("title=It's", YtDlpArgs.bookTags("It's", "B", null, 1).ffmpegFields().first())
    }

    @Test
    fun musicSplitsArtistFromName() {
        val args = YtDlpArgs.music(template, "Океан Ельзи - Обійми", null, AudioFormat.M4A)
        assertEquals(
            "Metadata+ffmpeg_o:-metadata title='Обійми' -metadata artist='Океан Ельзи'",
            args.value("--ppa"),
        )
        assertEquals("m4a", args.value("--audio-format"))
    }

    @Test
    fun musicMp3DownloadsOnlyAndTagsGoToFfmpeg() {
        val args = YtDlpArgs.music(template, "Океан Ельзи - Обійми", null, AudioFormat.MP3)
        assertEquals("bestaudio/best", args.value("-f"))
        assertFalse(args.has("-x"))
        assertFalse(args.has("--ppa"))
        assertEquals(
            listOf("title=Обійми", "artist=Океан Ельзи"),
            YtDlpArgs.musicTags("Океан Ельзи - Обійми", null).ffmpegFields(),
        )
    }

    @Test
    fun musicWithoutArtistHasTitleOnly() {
        val args = YtDlpArgs.music(template, "Просто назва", null, AudioFormat.M4A)
        assertEquals("Metadata+ffmpeg_o:-metadata title='Просто назва'", args.value("--ppa"))
    }

    @Test
    fun musicExplicitArtistWins() {
        val args = YtDlpArgs.music(template, "A - B", "Хтось", AudioFormat.M4A)
        assertEquals(
            "Metadata+ffmpeg_o:-metadata title='A - B' -metadata artist='Хтось'",
            args.value("--ppa"),
        )
    }

    @Test
    fun musicExplicitArtistMatchingPrefixDropsItFromTitle() {
        val args = YtDlpArgs.music(template, "Океан Ельзи - Обійми", " океан ельзи ", AudioFormat.M4A)
        assertEquals(
            "Metadata+ffmpeg_o:-metadata title='Обійми' -metadata artist='океан ельзи'",
            args.value("--ppa"),
        )
    }

    @Test
    fun mp4UsesHeightSelectorsAndMergesToMp4() {
        assertEquals("bv*+ba/b", YtDlpArgs.video(template, VideoFormat.MP4, "best").value("-f"))
        for (height in listOf(1080, 720, 480, 360)) {
            val args = YtDlpArgs.video(template, VideoFormat.MP4, height.toString())
            assertEquals("bv*[height<=$height]+ba/b[height<=$height]", args.value("-f"))
            assertEquals("mp4", args.value("--merge-output-format"))
            assertFalse(args.has("-x"))
        }
    }

    @Test
    fun webmPrefersWebmStreamsAndFallsBackToAnyCodec() {
        assertEquals(
            "bv*[ext=webm]+ba[ext=webm]/b[ext=webm]/bv*+ba/b",
            YtDlpArgs.video(template, VideoFormat.WEBM, "best").value("-f"),
        )
        for (height in listOf(1080, 720, 480, 360)) {
            val args = YtDlpArgs.video(template, VideoFormat.WEBM, height.toString())
            assertEquals(
                "bv*[ext=webm][height<=$height]+ba[ext=webm]/b[ext=webm][height<=$height]/" +
                    "bv*[height<=$height]+ba/b[height<=$height]",
                args.value("-f"),
            )
            assertEquals("webm/mkv", args.value("--merge-output-format"))
        }
    }

    @Test
    fun unknownQualityFallsBackToBest() {
        assertEquals("bv*+ba/b", YtDlpArgs.video(template, VideoFormat.MP4, "weird").value("-f"))
        assertEquals(
            "bv*[ext=webm]+ba[ext=webm]/b[ext=webm]/bv*+ba/b",
            YtDlpArgs.video(template, VideoFormat.WEBM, "999").value("-f"),
        )
    }

    @Test
    fun videoMp3OnlyDownloadsAudioRegardlessOfQuality() {
        for (quality in listOf("best", "720")) {
            val args = YtDlpArgs.video(template, VideoFormat.MP3, quality)
            assertEquals("bestaudio/best", args.value("-f"))
            assertFalse(args.has("-x"))
            assertFalse(args.has("--audio-format"))
            assertFalse(args.has("--merge-output-format"))
            assertTrue(args.has("--no-playlist"))
        }
    }

    @Test
    fun m4aPicksM4aAudioAndConvertsToM4a() {
        val args = YtDlpArgs.video(template, VideoFormat.M4A, "best")
        assertEquals("ba[ext=m4a]/ba", args.value("-f"))
        assertTrue(args.has("-x"))
        assertEquals("m4a", args.value("--audio-format"))
        assertEquals("0", args.value("--audio-quality"))
        assertFalse(args.has("--merge-output-format"))
    }

    @Test
    fun probeArgsAreFlatJson() {
        val args = YtDlpArgs.probe()
        assertTrue(args.has("--flat-playlist"))
        assertTrue(args.has("--dump-single-json"))
    }

    @Test
    fun availableQualitiesRespectMaxHeight() {
        assertEquals(listOf("best", "720", "480", "360"), VideoPresets.availableKeys(720))
        assertEquals(listOf("best", "480", "360"), VideoPresets.availableKeys(600))
        assertEquals(listOf("best"), VideoPresets.availableKeys(240))
        assertEquals(listOf("best"), VideoPresets.availableKeys(0))
        assertEquals(listOf("best", "1080", "720", "480", "360"), VideoPresets.availableKeys(2160))
        assertEquals(listOf("best", "1080", "720", "480", "360"), VideoPresets.availableKeys(null))
    }
}
