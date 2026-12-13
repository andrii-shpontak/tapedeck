package app.tapedeck.engine

import app.tapedeck.data.VideoFormat

object SizeEstimate {
    private const val BYTES_PER_KBIT_SECOND = 125.0

    // Mirrors the stream choice of the yt-dlp selectors in YtDlpArgs: the best video stream within the
    // height limit plus the best audio stream, or only the audio stream for audio formats.
    fun bytes(
        formats: List<ProbeFormat>,
        durationSeconds: Long?,
        format: VideoFormat,
        quality: String,
    ): Long? {
        if (format.audioOnly) {
            val audio = bestAudio(formats, preferredExt = if (format == VideoFormat.M4A) "m4a" else null)
                ?: return null
            return streamBytes(audio, durationSeconds)
        }
        val limit = quality.toIntOrNull()
        val preferredExt = if (format == VideoFormat.WEBM) "webm" else null
        val video = bestVideo(formats, limit, preferredExt) ?: return null
        val videoBytes = streamBytes(video, durationSeconds) ?: return null
        if (video.hasAudio()) return videoBytes
        val audio = bestAudio(formats, preferredExt) ?: return null
        val audioBytes = streamBytes(audio, durationSeconds) ?: return null
        return videoBytes + audioBytes
    }

    private fun ProbeFormat.hasVideo(): Boolean = !vcodec.isNullOrEmpty() && vcodec != "none"

    private fun ProbeFormat.hasAudio(): Boolean = !acodec.isNullOrEmpty() && acodec != "none"

    private fun bestVideo(formats: List<ProbeFormat>, limit: Int?, preferredExt: String?): ProbeFormat? {
        val candidates = formats.filter { it.hasVideo() && (limit == null || (it.height ?: Int.MAX_VALUE) <= limit) }
        val pool = preferredExt?.let { ext -> candidates.filter { it.ext == ext }.ifEmpty { null } } ?: candidates
        return pool.maxWithOrNull(compareBy<ProbeFormat>({ it.height ?: 0 }, { it.tbr ?: 0.0 }, { it.sizeBytes ?: 0L }))
    }

    private fun bestAudio(formats: List<ProbeFormat>, preferredExt: String?): ProbeFormat? {
        val candidates = formats.filter { it.hasAudio() && !it.hasVideo() }
        val pool = preferredExt?.let { ext -> candidates.filter { it.ext == ext }.ifEmpty { null } } ?: candidates
        return pool.maxWithOrNull(compareBy<ProbeFormat>({ it.tbr ?: 0.0 }, { it.sizeBytes ?: 0L }))
    }

    private fun streamBytes(format: ProbeFormat, durationSeconds: Long?): Long? {
        format.sizeBytes?.let { return it }
        val tbr = format.tbr ?: return null
        val duration = durationSeconds?.takeIf { it > 0 } ?: return null
        return (tbr * BYTES_PER_KBIT_SECOND * duration).toLong()
    }
}
