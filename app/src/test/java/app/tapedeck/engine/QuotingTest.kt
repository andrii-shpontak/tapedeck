package app.tapedeck.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuotingTest {
    @Test
    fun quotesPlainText() {
        assertEquals("'abc'", shlexQuote("abc"))
    }

    @Test
    fun quotesEmptyString() {
        assertEquals("''", shlexQuote(""))
    }

    @Test
    fun escapesSingleQuote() {
        assertEquals("'it'\"'\"'s'", shlexQuote("it's"))
    }

    @Test
    fun keepsSpacesAndDoubleQuotes() {
        assertEquals("'a \"b\" c'", shlexQuote("a \"b\" c"))
    }

    @Test
    fun splitsArtistAndTitle() {
        assertEquals(ArtistTitle("Океан Ельзи", "Обійми"), splitArtistTitle("Океан Ельзи - Обійми"))
    }

    @Test
    fun splitsOnFirstSeparatorOnly() {
        assertEquals(ArtistTitle("A", "B - C"), splitArtistTitle("A - B - C"))
    }

    @Test
    fun splitsOnEnDash() {
        assertEquals(ArtistTitle("A", "B"), splitArtistTitle("A – B"))
    }

    @Test
    fun noSeparatorGivesTitleOnly() {
        assertEquals(ArtistTitle(null, "Просто назва"), splitArtistTitle("Просто назва"))
    }

    @Test
    fun hyphenInsideWordIsNotSeparator() {
        assertEquals(ArtistTitle(null, "Rock-n-roll"), splitArtistTitle("Rock-n-roll"))
    }

    @Test
    fun emptySideGivesTitleOnly() {
        assertEquals(ArtistTitle(null, "- Title"), splitArtistTitle("- Title"))
    }

    @Test
    fun extractsFirstUrl() {
        assertEquals(
            "https://youtu.be/abc?t=5",
            extractFirstUrl("Дивись: https://youtu.be/abc?t=5. Круто"),
        )
        assertNull(extractFirstUrl("без посилання"))
    }
}
