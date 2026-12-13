package app.tapedeck.engine

private val POST_PROCESSOR_LINE = Regex(
    "^\\[(ExtractAudio|Merger|Metadata|VideoRemuxer|VideoConvertor|EmbedThumbnail|" +
        "Fixup\\w*|ffmpeg|MoveFiles|ModifyChapters|SponsorBlock)]",
)

object YtDlpOutput {
    fun isPostProcessing(line: String): Boolean = POST_PROCESSOR_LINE.containsMatchIn(line.trimStart())
}
