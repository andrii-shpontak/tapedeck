package app.tapedeck.ui

import android.net.Uri

object Routes {
    const val URL_ARG = "url"
    const val BOOK_ID_ARG = "bookId"

    const val BOOKS = "books"
    const val MUSIC = "music?url={url}"
    const val VIDEO = "video?url={url}"
    const val SETTINGS = "settings"
    const val BOOK_DETAIL = "book/{bookId}?url={url}"
    const val SHARE = "share?url={url}"

    fun music(url: String? = null): String = withUrl("music", url)

    fun video(url: String? = null): String = withUrl("video", url)

    fun bookDetail(bookId: Long, url: String? = null): String = withUrl("book/$bookId", url)

    fun share(url: String? = null): String = withUrl("share", url)

    private fun withUrl(base: String, url: String?): String =
        if (url.isNullOrBlank()) base else "$base?url=${Uri.encode(url)}"
}
