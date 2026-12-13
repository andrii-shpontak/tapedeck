package app.tapedeck.ui.flow

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tapedeck.R
import app.tapedeck.TapedeckApp
import app.tapedeck.data.AudioFormat
import app.tapedeck.data.BookSummary
import app.tapedeck.data.BookTarget
import app.tapedeck.data.MusicDraft
import app.tapedeck.data.PartDraft
import app.tapedeck.data.VideoDraft
import app.tapedeck.data.VideoFormat
import app.tapedeck.engine.ProbeEntry
import app.tapedeck.engine.ProbeFormat
import app.tapedeck.engine.ProbeResult
import app.tapedeck.engine.VideoPresets
import app.tapedeck.engine.extractFirstUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class FlowType { BOOK, MUSIC, VIDEO }

enum class BookMode { SINGLE, MULTI, PLAYLIST }

enum class MusicMode { SINGLE, PLAYLIST }

data class UrlSlot(
    val id: Int = 0,
    val url: String = "",
    val probing: Boolean = false,
    val resolvedUrl: String? = null,
    val sourceTitle: String? = null,
    val name: String = "",
    val error: String? = null,
) {
    val found: Boolean get() = resolvedUrl != null
}

data class PlaylistItem(
    val id: Int,
    val url: String,
    val sourceTitle: String,
    val name: String,
    val checked: Boolean = true,
)

data class PlaylistState(
    val url: String = "",
    val probing: Boolean = false,
    val title: String = "",
    val items: List<PlaylistItem>? = null,
) {
    val selectedCount: Int get() = items.orEmpty().count { it.checked }
}

data class BookState(
    val selectedBookId: Long? = null,
    val newName: String = "",
    val newAuthor: String = "",
    val mode: BookMode = BookMode.SINGLE,
    val single: UrlSlot = UrlSlot(),
    val rows: List<UrlSlot> = listOf(UrlSlot(id = 1)),
    val playlist: PlaylistState = PlaylistState(),
    val format: AudioFormat = AudioFormat.M4A,
) {
    val partCount: Int
        get() = when (mode) {
            BookMode.SINGLE -> if (single.found) 1 else 0
            BookMode.MULTI -> rows.count { it.found }
            BookMode.PLAYLIST -> playlist.selectedCount
        }

    val canSubmit: Boolean get() = partCount > 0 && (selectedBookId != null || newName.isNotBlank())
}

data class MusicState(
    val mode: MusicMode = MusicMode.SINGLE,
    val single: UrlSlot = UrlSlot(),
    val artist: String = "",
    val playlist: PlaylistState = PlaylistState(),
    val format: AudioFormat = AudioFormat.MP3,
) {
    val canSubmit: Boolean
        get() = when (mode) {
            MusicMode.SINGLE -> single.found && single.name.isNotBlank()
            MusicMode.PLAYLIST -> playlist.selectedCount > 0
        }
}

data class VideoSingle(
    val resolvedUrl: String,
    val sourceTitle: String,
    val name: String,
    val qualities: List<String>,
    val formats: List<ProbeFormat>,
    val durationSeconds: Long?,
)

data class VideoState(
    val url: String = "",
    val probing: Boolean = false,
    val format: VideoFormat = VideoFormat.MP4,
    val quality: String = VideoPresets.BEST,
    val single: VideoSingle? = null,
    val playlist: List<ProbeEntry>? = null,
    val error: String? = null,
) {
    val canSubmit: Boolean get() = (single?.name?.isNotBlank() == true) || playlist != null
}

data class FlowUi(
    val type: FlowType? = null,
    val sharedUrl: String? = null,
    val book: BookState = BookState(),
    val music: MusicState = MusicState(),
    val video: VideoState = VideoState(),
    val submitting: Boolean = false,
)

internal fun Context.probeFailureText(failure: ProbeResult.Failure): String {
    val detail = failure.detail
    return if (detail.isNullOrBlank()) {
        failure.message
    } else {
        getString(R.string.probe_failed_detail, failure.message, detail)
    }
}

class NewDownloadViewModel(
    private val app: TapedeckApp,
    initialUrl: String?,
    initialBookId: Long?,
) : ViewModel() {
    private val repository = app.repository
    private val vmId = UUID.randomUUID().toString()
    private val probeIds = mutableSetOf<String>()
    private var probeCounter = 0
    private var nextId = 100
    private var sharedUrlPending: String? = initialUrl?.takeIf { it.isNotBlank() }

    private val uiState = MutableStateFlow(
        FlowUi(
            type = if (initialBookId != null) FlowType.BOOK else null,
            sharedUrl = sharedUrlPending,
            book = BookState(selectedBookId = initialBookId),
        ),
    )
    val ui: StateFlow<FlowUi> = uiState.asStateFlow()

    val books: StateFlow<List<BookSummary>> = repository.observeBookSummaries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    private val queuedChannel = Channel<Unit>(Channel.BUFFERED)
    val queued: Flow<Unit> = queuedChannel.receiveAsFlow()

    override fun onCleared() {
        probeIds.forEach { app.ytDlp.cancelProcess(it) }
    }

    fun pickType(type: FlowType) {
        uiState.update { it.copy(type = type) }
        val shared = sharedUrlPending ?: return
        sharedUrlPending = null
        when (type) {
            FlowType.BOOK -> {
                setSingleUrl(FlowType.BOOK, shared)
                probeSingle(FlowType.BOOK)
            }
            FlowType.MUSIC -> {
                setSingleUrl(FlowType.MUSIC, shared)
                probeSingle(FlowType.MUSIC)
            }
            FlowType.VIDEO -> {
                setVideoUrl(shared)
                probeVideo()
            }
        }
    }

    fun toStep1() = uiState.update { it.copy(type = null) }

    private fun message(text: String) {
        messageChannel.trySend(text)
    }

    private fun launchProbe(
        rawUrl: String,
        begin: () -> Unit,
        end: () -> Unit,
        onFailure: (text: String) -> Unit = {},
        onSuccess: (url: String, result: ProbeResult) -> Unit,
    ) {
        val url = extractFirstUrl(rawUrl)
        if (url == null) {
            val text = app.getString(R.string.invalid_url)
            message(text)
            onFailure(text)
            return
        }
        begin()
        val processId = "probe-$vmId-${probeCounter++}"
        probeIds += processId
        viewModelScope.launch {
            val result = app.ytDlp.probe(url, processId)
            probeIds -= processId
            end()
            if (result is ProbeResult.Failure) {
                val text = app.probeFailureText(result)
                message(text)
                onFailure(text)
            } else {
                onSuccess(url, result)
            }
        }
    }

    private fun newItems(entries: List<ProbeEntry>): List<PlaylistItem> =
        entries.map { PlaylistItem(nextId++, it.url, it.title, it.title) }

    private fun updateBook(transform: (BookState) -> BookState) = uiState.update { it.copy(book = transform(it.book)) }

    private fun updateMusic(transform: (MusicState) -> MusicState) =
        uiState.update { it.copy(music = transform(it.music)) }

    private fun updateVideo(transform: (VideoState) -> VideoState) =
        uiState.update { it.copy(video = transform(it.video)) }

    private fun updateSingle(type: FlowType, transform: (UrlSlot) -> UrlSlot) {
        if (type == FlowType.BOOK) updateBook { it.copy(single = transform(it.single)) }
        else updateMusic { it.copy(single = transform(it.single)) }
    }

    private fun updatePlaylist(type: FlowType, transform: (PlaylistState) -> PlaylistState) {
        if (type == FlowType.BOOK) updateBook { it.copy(playlist = transform(it.playlist)) }
        else updateMusic { it.copy(playlist = transform(it.playlist)) }
    }

    private fun showPlaylist(type: FlowType, sourceUrl: String, title: String, entries: List<ProbeEntry>) {
        updatePlaylist(type) { it.copy(url = sourceUrl, probing = false, title = title, items = newItems(entries)) }
        if (type == FlowType.BOOK) updateBook { it.copy(mode = BookMode.PLAYLIST) }
        else updateMusic { it.copy(mode = MusicMode.PLAYLIST) }
    }

    fun setBookMode(mode: BookMode) = updateBook { it.copy(mode = mode) }

    fun setMusicMode(mode: MusicMode) = updateMusic { it.copy(mode = mode) }

    fun setBookFormat(format: AudioFormat) = updateBook { it.copy(format = format) }

    fun setMusicFormat(format: AudioFormat) = updateMusic { it.copy(format = format) }

    fun selectBook(bookId: Long?) = updateBook { it.copy(selectedBookId = bookId) }

    fun setNewName(name: String) = updateBook { it.copy(newName = name) }

    fun setNewAuthor(author: String) = updateBook { it.copy(newAuthor = author) }

    fun setSingleUrl(type: FlowType, url: String) =
        updateSingle(type) { it.copy(url = url, resolvedUrl = null, error = null) }

    fun setSingleName(type: FlowType, name: String) = updateSingle(type) { it.copy(name = name) }

    fun probeSingle(type: FlowType) {
        val slot = if (type == FlowType.BOOK) uiState.value.book.single else uiState.value.music.single
        if (slot.probing) return
        launchProbe(
            rawUrl = slot.url,
            begin = { updateSingle(type) { it.copy(probing = true, resolvedUrl = null, error = null) } },
            end = { updateSingle(type) { it.copy(probing = false) } },
            onFailure = { text -> updateSingle(type) { it.copy(error = text) } },
        ) { url, result ->
            when (result) {
                is ProbeResult.Single -> updateSingle(type) {
                    it.copy(resolvedUrl = url, sourceTitle = result.title, name = result.title)
                }
                is ProbeResult.Playlist -> showPlaylist(type, slot.url, result.title, result.entries)
                is ProbeResult.Failure -> Unit
            }
        }
    }

    fun setMusicArtist(artist: String) = updateMusic { it.copy(artist = artist) }

    fun setRowUrl(id: Int, url: String) = updateRow(id) { it.copy(url = url, resolvedUrl = null, error = null) }

    fun setRowName(id: Int, name: String) = updateRow(id) { it.copy(name = name) }

    private fun updateRow(id: Int, transform: (UrlSlot) -> UrlSlot) =
        updateBook { book -> book.copy(rows = book.rows.map { if (it.id == id) transform(it) else it }) }

    fun addRow() = updateBook { it.copy(rows = it.rows + UrlSlot(id = nextId++)) }

    fun removeRow(id: Int) = updateBook { book ->
        val rows = book.rows.filterNot { it.id == id }
        book.copy(rows = rows.ifEmpty { listOf(UrlSlot(id = nextId++)) })
    }

    fun moveRow(id: Int, up: Boolean) = updateBook { it.copy(rows = it.rows.moved(id, up) { row -> row.id }) }

    fun probeRow(id: Int) {
        val row = uiState.value.book.rows.firstOrNull { it.id == id } ?: return
        if (row.probing) return
        launchProbe(
            rawUrl = row.url,
            begin = { updateRow(id) { it.copy(probing = true, resolvedUrl = null, error = null) } },
            end = { updateRow(id) { it.copy(probing = false) } },
            onFailure = { text -> updateRow(id) { it.copy(error = text) } },
        ) { url, result ->
            when (result) {
                is ProbeResult.Single -> updateRow(id) {
                    it.copy(resolvedUrl = url, sourceTitle = result.title, name = result.title)
                }
                is ProbeResult.Playlist -> showPlaylist(FlowType.BOOK, row.url, result.title, result.entries)
                is ProbeResult.Failure -> Unit
            }
        }
    }

    fun setPlaylistUrl(type: FlowType, url: String) = updatePlaylist(type) { it.copy(url = url) }

    fun setPlaylistTitle(type: FlowType, title: String) = updatePlaylist(type) { it.copy(title = title) }

    fun probePlaylist(type: FlowType) {
        val playlist = if (type == FlowType.BOOK) uiState.value.book.playlist else uiState.value.music.playlist
        if (playlist.probing) return
        launchProbe(
            rawUrl = playlist.url,
            begin = { updatePlaylist(type) { it.copy(probing = true, items = null) } },
            end = { updatePlaylist(type) { it.copy(probing = false) } },
        ) { url, result ->
            when (result) {
                is ProbeResult.Playlist -> updatePlaylist(type) {
                    it.copy(title = result.title, items = newItems(result.entries))
                }
                is ProbeResult.Single -> updatePlaylist(type) {
                    it.copy(title = result.title, items = newItems(listOf(ProbeEntry(url, result.title, result.durationSeconds))))
                }
                is ProbeResult.Failure -> Unit
            }
        }
    }

    private fun updateItems(type: FlowType, transform: (List<PlaylistItem>) -> List<PlaylistItem>) =
        updatePlaylist(type) { playlist -> playlist.copy(items = playlist.items?.let(transform)) }

    fun toggleItem(type: FlowType, id: Int) =
        updateItems(type) { items -> items.map { if (it.id == id) it.copy(checked = !it.checked) else it } }

    fun setAllItems(type: FlowType, checked: Boolean) =
        updateItems(type) { items -> items.map { it.copy(checked = checked) } }

    fun setItemName(type: FlowType, id: Int, name: String) =
        updateItems(type) { items -> items.map { if (it.id == id) it.copy(name = name) else it } }

    fun moveItem(type: FlowType, id: Int, up: Boolean) =
        updateItems(type) { items -> items.moved(id, up) { it.id } }

    fun setVideoUrl(url: String) =
        updateVideo { it.copy(url = url, single = null, playlist = null, error = null) }

    fun setFormat(format: VideoFormat) = updateVideo { it.copy(format = format) }

    fun setQuality(quality: String) = updateVideo { it.copy(quality = quality) }

    fun setVideoName(name: String) = updateVideo { video -> video.copy(single = video.single?.copy(name = name)) }

    fun probeVideo() {
        val video = uiState.value.video
        if (video.probing) return
        launchProbe(
            rawUrl = video.url,
            begin = {
                updateVideo {
                    it.copy(probing = true, single = null, playlist = null, quality = VideoPresets.BEST, error = null)
                }
            },
            end = { updateVideo { it.copy(probing = false) } },
            onFailure = { text -> updateVideo { it.copy(error = text) } },
        ) { url, result ->
            when (result) {
                is ProbeResult.Single -> updateVideo {
                    it.copy(
                        single = VideoSingle(
                            resolvedUrl = url,
                            sourceTitle = result.title,
                            name = result.title,
                            qualities = VideoPresets.availableKeys(result.heights.maxOrNull()),
                            formats = result.formats,
                            durationSeconds = result.durationSeconds,
                        ),
                    )
                }
                is ProbeResult.Playlist -> updateVideo { it.copy(playlist = result.entries) }
                is ProbeResult.Failure -> Unit
            }
        }
    }

    fun submit() {
        val state = uiState.value
        if (state.submitting) return
        uiState.update { it.copy(submitting = true) }
        viewModelScope.launch {
            try {
                withContext(NonCancellable) {
                    when (state.type) {
                        FlowType.BOOK -> submitBook(state.book)
                        FlowType.MUSIC -> submitMusic(state.music)
                        FlowType.VIDEO -> submitVideo(state.video)
                        null -> Unit
                    }
                }
                queuedChannel.send(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                uiState.update { it.copy(submitting = false) }
                message(app.getString(R.string.flow_submit_failed))
            }
        }
    }

    private suspend fun submitBook(book: BookState) {
        val drafts = when (book.mode) {
            BookMode.SINGLE -> listOfNotNull(book.single.toPartDraft())
            BookMode.MULTI -> book.rows.mapNotNull { it.toPartDraft() }
            BookMode.PLAYLIST -> book.playlist.items.orEmpty().filter { it.checked }.map { PartDraft(it.url, it.name) }
        }
        val target = book.selectedBookId?.let { BookTarget.Existing(it) }
            ?: BookTarget.New(book.newName, book.newAuthor.ifBlank { null })
        repository.queueBookParts(target, drafts, book.format)
    }

    private fun UrlSlot.toPartDraft(): PartDraft? = resolvedUrl?.let { PartDraft(it, name) }

    private suspend fun submitMusic(music: MusicState) {
        when (music.mode) {
            MusicMode.SINGLE -> {
                val single = music.single
                val url = single.resolvedUrl ?: return
                repository.queueMusic(
                    listOf(MusicDraft(url, single.sourceTitle, single.name, music.artist.ifBlank { null })),
                    subfolder = null,
                    format = music.format,
                )
            }
            MusicMode.PLAYLIST -> {
                val drafts = music.playlist.items.orEmpty()
                    .filter { it.checked }
                    .map { MusicDraft(it.url, it.sourceTitle, it.name) }
                repository.queueMusic(drafts, music.playlist.title, music.format)
            }
        }
    }

    private suspend fun submitVideo(video: VideoState) {
        val quality = if (video.format.audioOnly) VideoPresets.BEST else video.quality
        val single = video.single
        val drafts = if (single != null) {
            listOf(VideoDraft(single.resolvedUrl, single.sourceTitle, single.name))
        } else {
            video.playlist.orEmpty().map { VideoDraft(it.url, it.title, it.title) }
        }
        repository.queueVideo(drafts, video.format, quality)
    }
}

private fun <T> List<T>.moved(id: Int, up: Boolean, idOf: (T) -> Int): List<T> {
    val index = indexOfFirst { idOf(it) == id }
    val target = if (up) index - 1 else index + 1
    if (index < 0 || target !in indices) return this
    return toMutableList().also { list ->
        val item = list.removeAt(index)
        list.add(target, item)
    }
}
