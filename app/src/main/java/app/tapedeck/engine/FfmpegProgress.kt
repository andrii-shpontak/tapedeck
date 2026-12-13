package app.tapedeck.engine

private val DURATION = Regex("""^\s*Duration:\s*(\d+):(\d{2}):(\d{2}(?:\.\d+)?),""")
private val OUT_TIME = Regex("""^out_time_(?:us|ms)=(-?\d+)\s*$""")

object FfmpegOutput {
    fun parseDurationSeconds(line: String): Double? {
        val match = DURATION.find(line) ?: return null
        val (hours, minutes, seconds) = match.destructured
        return hours.toInt() * 3600.0 + minutes.toInt() * 60.0 + seconds.toDouble()
    }

    // Despite its name out_time_ms is in microseconds too.
    fun parseOutTimeSeconds(line: String): Double? {
        val micros = OUT_TIME.find(line.trim())?.groupValues?.get(1)?.toLongOrNull() ?: return null
        return if (micros < 0) null else micros / 1_000_000.0
    }
}

class FfmpegProgressParser(totalSeconds: Double? = null) {
    @Volatile
    private var total: Double? = totalSeconds?.takeIf { it > 0 }

    // Only the first Duration line counts: it describes the input, later ones may describe other streams or outputs.
    fun onStderrLine(line: String) {
        if (total != null) return
        total = FfmpegOutput.parseDurationSeconds(line)?.takeIf { it > 0 }
    }

    fun percentFor(stdoutLine: String): Float? {
        val duration = total ?: return null
        val seconds = FfmpegOutput.parseOutTimeSeconds(stdoutLine) ?: return null
        return (seconds / duration * 100).toFloat().coerceIn(0f, 100f)
    }
}
