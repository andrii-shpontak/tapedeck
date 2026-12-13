package app.tapedeck.ui

import app.tapedeck.ui.common.SizeText
import app.tapedeck.ui.common.daysAgo
import app.tapedeck.ui.common.sizeText
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class FormattingTest {
    @Test
    fun sizesUseDecimalMegabytes() {
        assertEquals(SizeText("120", false), sizeText(120_400_000))
        assertEquals(SizeText("52", false), sizeText(51_600_000))
        assertEquals(SizeText("7,4", false), sizeText(7_400_000))
        assertEquals(SizeText("7", false), sizeText(7_000_000))
        assertEquals(SizeText("0,5", false), sizeText(500_000))
    }

    @Test
    fun largeSizesSwitchToGigabytes() {
        assertEquals(SizeText("1,5", true), sizeText(1_500_000_000))
        assertEquals(SizeText("999", false), sizeText(999_000_000))
    }

    private val zone = ZoneId.of("Europe/Kyiv")

    private fun millis(day: Int, hour: Int) =
        ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun daysAgoCountsCalendarDaysNotHours() {
        assertEquals(0, daysAgo(millis(13, 23), millis(13, 1), zone))
        assertEquals(1, daysAgo(millis(13, 1), millis(12, 23), zone))
        assertEquals(3, daysAgo(millis(13, 12), millis(10, 12), zone))
    }
}
