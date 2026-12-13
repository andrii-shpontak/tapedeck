package app.tapedeck.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ErrorLineTest {
    @Test
    fun picksLastErrorLine() {
        val stderr = "WARNING: x\nERROR: first\nsome noise\nERROR: second\ntrailing\n"
        assertEquals("ERROR: second", extractErrorLine(stderr))
    }

    @Test
    fun fallsBackToLastNonEmptyLine() {
        assertEquals("last line", extractErrorLine("first\n\nlast line  \n\n"))
    }

    @Test
    fun emptyInputGivesNull() {
        assertNull(extractErrorLine(""))
        assertNull(extractErrorLine("  \n \n"))
    }

    @Test
    fun trimsTo500() {
        val long = "ERROR: " + "x".repeat(1000)
        assertEquals(500, extractErrorLine(long)?.length)
    }
}
