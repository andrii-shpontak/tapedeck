package app.tapedeck.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListingsTest {
    private var nextId = 1L

    private fun item(
        kind: DownloadKind,
        status: DownloadStatus,
        bookId: Long? = null,
        queuedAt: Long? = null,
        createdAt: Long = 0,
        completedAt: Long? = null,
        name: String = "n",
    ) = DownloadEntity(
        id = nextId++,
        kind = kind,
        bookId = bookId,
        url = "u",
        displayName = name,
        status = status,
        queuedAt = queuedAt,
        createdAt = createdAt,
        completedAt = completedAt,
    )

    private val book = BookSummary(id = 1, name = "Книга", author = null, total = 8, done = 3)

    @Test
    fun activitySectionsAreOrderedRunningQueuedFailed() {
        val items = listOf(
            item(DownloadKind.MUSIC, DownloadStatus.FAILED),
            item(DownloadKind.MUSIC, DownloadStatus.QUEUED, queuedAt = 5),
            item(DownloadKind.VIDEO, DownloadStatus.RUNNING),
        )
        val sections = buildActivity(items, emptyList())
        assertEquals(
            listOf(DownloadStatus.RUNNING, DownloadStatus.QUEUED, DownloadStatus.FAILED),
            sections.map { it.status },
        )
        assertEquals(listOf(1, 1, 1), sections.map { it.count })
    }

    @Test
    fun activityOmitsEmptySectionsAndDoneItems() {
        val items = listOf(
            item(DownloadKind.MUSIC, DownloadStatus.DONE),
            item(DownloadKind.MUSIC, DownloadStatus.CANCELLED),
            item(DownloadKind.MUSIC, DownloadStatus.QUEUED, queuedAt = 1),
        )
        assertEquals(listOf(DownloadStatus.QUEUED), buildActivity(items, emptyList()).map { it.status })
    }

    @Test
    fun queuedItemsKeepFifoOrder() {
        val late = item(DownloadKind.MUSIC, DownloadStatus.QUEUED, queuedAt = 20)
        val early = item(DownloadKind.MUSIC, DownloadStatus.QUEUED, queuedAt = 10)
        val section = buildActivity(listOf(late, early), emptyList()).single()
        assertEquals(listOf(early, late), section.entries.map { (it as ActivityEntry.Single).item })
    }

    @Test
    fun bookPartsAreGroupedUnderOneHeaderAtFirstPartPosition() {
        val first = item(DownloadKind.BOOK_PART, DownloadStatus.QUEUED, bookId = 1, queuedAt = 1)
        val song = item(DownloadKind.MUSIC, DownloadStatus.QUEUED, queuedAt = 2)
        val second = item(DownloadKind.BOOK_PART, DownloadStatus.QUEUED, bookId = 1, queuedAt = 3)
        val entries = buildActivity(listOf(second, song, first), listOf(book)).single().entries
        assertEquals(2, entries.size)
        val group = entries[0] as ActivityEntry.Group
        assertEquals(listOf(first, second), group.items)
        assertEquals("Книга", group.name)
        assertEquals(3, group.done)
        assertEquals(8, group.total)
        assertEquals(song, (entries[1] as ActivityEntry.Single).item)
    }

    @Test
    fun sameBookGetsAGroupInEverySectionItHasParts() {
        val running = item(DownloadKind.BOOK_PART, DownloadStatus.RUNNING, bookId = 1)
        val failed = item(DownloadKind.BOOK_PART, DownloadStatus.FAILED, bookId = 1)
        val sections = buildActivity(listOf(running, failed), listOf(book))
        assertEquals(2, sections.size)
        assertTrue(sections.all { it.entries.single() is ActivityEntry.Group })
    }

    @Test
    fun sectionCountCountsDownloadsNotGroups() {
        val parts = (1..3).map { item(DownloadKind.BOOK_PART, DownloadStatus.QUEUED, bookId = 1, queuedAt = it.toLong()) }
        val section = buildActivity(parts, listOf(book)).single()
        assertEquals(3, section.count)
        assertEquals(1, section.entries.size)
    }

    @Test
    fun bookPartWithUnknownBookIsShownAsPlainItem() {
        val orphan = item(DownloadKind.BOOK_PART, DownloadStatus.QUEUED, bookId = 99, queuedAt = 1)
        val entry = buildActivity(listOf(orphan), listOf(book)).single().entries.single()
        assertTrue(entry is ActivityEntry.Single)
    }

    private fun history(id: Long, lastCompletedAt: Long) =
        BookHistory(id, "Книга $id", null, total = 4, done = 2, sizeBytes = 10, lastCompletedAt = lastCompletedAt)

    @Test
    fun historyIsNewestFirstAcrossBooksAndItems() {
        val oldSong = item(DownloadKind.MUSIC, DownloadStatus.DONE, createdAt = 1, completedAt = 100)
        val newVideo = item(DownloadKind.VIDEO, DownloadStatus.DONE, createdAt = 2, completedAt = 300)
        val entries = buildHistory(listOf(oldSong, newVideo), listOf(history(1, 200)), HistoryFilter.ALL)
        assertEquals(
            listOf<HistoryEntry>(HistoryEntry.Item(newVideo), HistoryEntry.Book(history(1, 200)), HistoryEntry.Item(oldSong)),
            entries,
        )
    }

    @Test
    fun cancelledItemsSortByCreationTime() {
        val done = item(DownloadKind.MUSIC, DownloadStatus.DONE, createdAt = 1, completedAt = 50)
        val cancelled = item(DownloadKind.MUSIC, DownloadStatus.CANCELLED, createdAt = 80)
        val entries = buildHistory(listOf(done, cancelled), emptyList(), HistoryFilter.ALL)
        assertEquals(listOf(cancelled, done), entries.map { (it as HistoryEntry.Item).item })
    }

    @Test
    fun filtersSelectOneKind() {
        val song = item(DownloadKind.MUSIC, DownloadStatus.DONE, completedAt = 1)
        val video = item(DownloadKind.VIDEO, DownloadStatus.DONE, completedAt = 2)
        val books = listOf(history(1, 3))
        val items = listOf(song, video)
        assertEquals(listOf<HistoryEntry>(HistoryEntry.Book(books[0])), buildHistory(items, books, HistoryFilter.BOOKS))
        assertEquals(listOf<HistoryEntry>(HistoryEntry.Item(song)), buildHistory(items, books, HistoryFilter.MUSIC))
        assertEquals(listOf<HistoryEntry>(HistoryEntry.Item(video)), buildHistory(items, books, HistoryFilter.VIDEO))
        assertEquals(3, buildHistory(items, books, HistoryFilter.ALL).size)
    }

    @Test
    fun bookPartsNeverAppearAsHistoryItems() {
        val part = item(DownloadKind.BOOK_PART, DownloadStatus.DONE, bookId = 1, completedAt = 1)
        assertTrue(buildHistory(listOf(part), emptyList(), HistoryFilter.ALL).isEmpty())
    }
}
