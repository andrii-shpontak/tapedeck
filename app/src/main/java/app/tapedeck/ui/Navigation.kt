package app.tapedeck.ui

import android.net.Uri

object Routes {
    const val URL_ARG = "url"
    const val BOOK_ID_ARG = "bookId"
    const val NO_BOOK = -1L

    const val ACTIVITY = "activity"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val BOOK_DETAIL = "book/{bookId}"
    const val FLOW = "flow?url={url}&bookId={bookId}"
    const val SHARE_NONE = "share-none"

    fun bookDetail(bookId: Long): String = "book/$bookId"

    fun flow(url: String? = null, bookId: Long? = null): String {
        val params = listOfNotNull(
            url?.takeIf { it.isNotBlank() }?.let { "$URL_ARG=${Uri.encode(it)}" },
            bookId?.let { "$BOOK_ID_ARG=$it" },
        )
        return if (params.isEmpty()) "flow" else "flow?" + params.joinToString("&")
    }
}
