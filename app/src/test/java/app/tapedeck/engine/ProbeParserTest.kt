package app.tapedeck.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProbeParserTest {
    @Test
    fun playlistWithUrlEntries() {
        val json = """
            {"_type":"playlist","title":"Мій плейлист","entries":[
              {"url":"https://example.com/a","title":"Перша","duration":61.5},
              {"url":"https://example.com/b","title":"Друга","duration":null}
            ]}
        """.trimIndent()
        val result = ProbeParser.parse(json) as ProbeResult.Playlist
        assertEquals("Мій плейлист", result.title)
        assertEquals(
            listOf(
                ProbeEntry("https://example.com/a", "Перша", 61L),
                ProbeEntry("https://example.com/b", "Друга", null),
            ),
            result.entries,
        )
    }

    @Test
    fun playlistWithIdOnlyYoutubeEntries() {
        val json = """
            {"_type":"playlist","title":"P","entries":[
              {"id":"abc123","ie_key":"Youtube","title":"One"},
              {"id":"zzz","ie_key":"Vimeo","title":"Skipped"},
              {"title":"No url and no id"},
              null,
              {"id":"def456","ie_key":"Youtube"}
            ]}
        """.trimIndent()
        val result = ProbeParser.parse(json) as ProbeResult.Playlist
        assertEquals(
            listOf(
                ProbeEntry("https://www.youtube.com/watch?v=abc123", "One", null),
                ProbeEntry("https://www.youtube.com/watch?v=def456", "https://www.youtube.com/watch?v=def456", null),
            ),
            result.entries,
        )
    }

    @Test
    fun emptyPlaylistIsFailure() {
        val result = ProbeParser.parse("""{"_type":"playlist","title":"P","entries":[]}""")
        assertTrue(result is ProbeResult.Failure)
    }

    @Test
    fun singleVideoCollectsHeights() {
        val json = """
            {"_type":"video","title":"Відео","duration":125,"formats":[
              {"vcodec":"none","acodec":"opus","height":null},
              {"vcodec":"avc1","height":360},
              {"vcodec":"vp9","height":1080},
              {"vcodec":"avc1","height":720},
              {"vcodec":"vp9","height":720},
              {"vcodec":"none","height":2160}
            ]}
        """.trimIndent()
        val result = ProbeParser.parse(json) as ProbeResult.Single
        assertEquals("Відео", result.title)
        assertEquals(125L, result.durationSeconds)
        assertEquals(listOf(1080, 720, 360), result.heights)
    }

    @Test
    fun singleVideoWithoutFormatsHasNoHeights() {
        val result = ProbeParser.parse("""{"title":"T"}""") as ProbeResult.Single
        assertEquals("T", result.title)
        assertNull(result.durationSeconds)
        assertTrue(result.heights.isEmpty())
    }

    @Test
    fun malformedJsonIsFailure() {
        val result = ProbeParser.parse("not json {")
        assertTrue(result is ProbeResult.Failure)
        assertEquals(ProbeParser.MSG_BAD_RESPONSE, (result as ProbeResult.Failure).message)
    }

    @Test
    fun failureFromStderrKeepsRawLine() {
        val failure = ProbeParser.failure("WARNING: x\nERROR: Video unavailable\n")
        assertEquals(ProbeParser.MSG_FAILED, failure.message)
        assertEquals("ERROR: Video unavailable", failure.detail)
    }

    @Test
    fun singleVideoKeepsPerFormatFields() {
        val json = """
            {"title":"T","duration":100,"formats":[
              {"format_id":"251","ext":"webm","vcodec":"none","acodec":"opus","tbr":130.5,"filesize":1630000},
              {"format_id":"137","ext":"mp4","vcodec":"avc1","acodec":"none","height":1080,"tbr":4000.0,"filesize_approx":50000000},
              {"format_id":"18","ext":"mp4","vcodec":"avc1","acodec":"mp4a","height":360,"filesize":null,"tbr":null}
            ]}
        """.trimIndent()
        val result = ProbeParser.parse(json) as ProbeResult.Single
        assertEquals(
            listOf(
                ProbeFormat(null, "webm", "none", "opus", 1_630_000L, 130.5),
                ProbeFormat(1080, "mp4", "avc1", "none", 50_000_000L, 4000.0),
                ProbeFormat(360, "mp4", "avc1", "mp4a", null, null),
            ),
            result.formats,
        )
        assertEquals(listOf(1080, 360), result.heights)
    }

    @Test
    fun exactFilesizeWinsOverApproximate() {
        val json = """{"formats":[{"vcodec":"avc1","height":720,"filesize":10,"filesize_approx":99}]}"""
        val result = ProbeParser.parse(json) as ProbeResult.Single
        assertEquals(10L, result.formats.single().sizeBytes)
    }

    @Test
    fun nonPositiveSizesAndHeightsAreIgnored() {
        val json = """{"formats":[{"vcodec":"avc1","height":0,"filesize":0,"tbr":0}]}"""
        val format = (ProbeParser.parse(json) as ProbeResult.Single).formats.single()
        assertNull(format.height)
        assertNull(format.sizeBytes)
        assertNull(format.tbr)
    }
}
