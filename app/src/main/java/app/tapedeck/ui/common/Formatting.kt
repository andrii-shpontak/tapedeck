package app.tapedeck.ui.common

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

data class SizeText(val number: String, val gigabytes: Boolean)

private val UK = Locale.forLanguageTag("uk")

// Decimal units: the same megabytes a file manager shows.
fun sizeText(bytes: Long): SizeText {
    val megabytes = bytes / 1_000_000.0
    return when {
        megabytes >= 1000 -> SizeText(String.format(UK, "%.1f", megabytes / 1000), gigabytes = true)
        megabytes < 10 -> SizeText(String.format(UK, "%.1f", megabytes).removeSuffix(",0"), gigabytes = false)
        else -> SizeText(Math.round(megabytes).toString(), gigabytes = false)
    }
}

fun daysAgo(nowMillis: Long, thenMillis: Long, zone: ZoneId): Long {
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val then = Instant.ofEpochMilli(thenMillis).atZone(zone).toLocalDate()
    return ChronoUnit.DAYS.between(then, today)
}
