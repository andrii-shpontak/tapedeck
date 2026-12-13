package app.tapedeck.data

sealed interface ActivityEntry {
    data class Single(val item: DownloadEntity) : ActivityEntry

    data class Group(
        val bookId: Long,
        val name: String,
        val done: Int,
        val total: Int,
        val items: List<DownloadEntity>,
    ) : ActivityEntry
}

data class ActivitySection(
    val status: DownloadStatus,
    val count: Int,
    val entries: List<ActivityEntry>,
)

private val ACTIVITY_ORDER = listOf(DownloadStatus.RUNNING, DownloadStatus.QUEUED, DownloadStatus.FAILED)

private fun DownloadEntity.activityOrder(): Long = queuedAt ?: createdAt

fun buildActivity(items: List<DownloadEntity>, books: List<BookSummary>): List<ActivitySection> {
    val summaries = books.associateBy { it.id }
    return ACTIVITY_ORDER.mapNotNull { status ->
        val inSection = items
            .filter { it.status == status }
            .sortedWith(compareBy({ it.activityOrder() }, { it.id }))
        if (inSection.isEmpty()) return@mapNotNull null
        val partsByBook = inSection.filter { it.kind == DownloadKind.BOOK_PART }.groupBy { it.bookId }
        val emitted = mutableSetOf<Long>()
        val entries = inSection.mapNotNull { item ->
            val summary = if (item.kind == DownloadKind.BOOK_PART) item.bookId?.let { summaries[it] } else null
            when {
                summary == null -> ActivityEntry.Single(item)
                emitted.add(summary.id) ->
                    ActivityEntry.Group(summary.id, summary.name, summary.done, summary.total, partsByBook.getValue(summary.id))
                else -> null
            }
        }
        ActivitySection(status, inSection.size, entries)
    }
}

enum class HistoryFilter { ALL, BOOKS, MUSIC, VIDEO }

sealed interface HistoryEntry {
    val sortKey: Long

    data class Book(val book: BookHistory) : HistoryEntry {
        override val sortKey: Long get() = book.lastCompletedAt
    }

    data class Item(val item: DownloadEntity) : HistoryEntry {
        override val sortKey: Long get() = item.completedAt ?: item.createdAt
    }
}

fun buildHistory(
    items: List<DownloadEntity>,
    books: List<BookHistory>,
    filter: HistoryFilter,
): List<HistoryEntry> {
    val bookEntries = if (filter == HistoryFilter.ALL || filter == HistoryFilter.BOOKS) {
        books.map { HistoryEntry.Book(it) }
    } else {
        emptyList()
    }
    val itemEntries = items
        .filter { item ->
            when (filter) {
                HistoryFilter.ALL -> true
                HistoryFilter.BOOKS -> false
                HistoryFilter.MUSIC -> item.kind == DownloadKind.MUSIC
                HistoryFilter.VIDEO -> item.kind == DownloadKind.VIDEO
            } && item.kind != DownloadKind.BOOK_PART
        }
        .map { HistoryEntry.Item(it) }
    return (bookEntries + itemEntries).sortedByDescending { it.sortKey }
}
