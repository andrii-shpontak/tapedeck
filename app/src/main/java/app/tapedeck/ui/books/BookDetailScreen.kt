package app.tapedeck.ui.books

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tapedeck.TapedeckApp
import app.tapedeck.R
import app.tapedeck.data.BookEntity
import app.tapedeck.data.DownloadEntity
import app.tapedeck.data.DownloadStatus
import app.tapedeck.data.PartDraft
import app.tapedeck.engine.ProbeResult
import app.tapedeck.engine.extractFirstUrl
import app.tapedeck.ui.common.DownloadProgress
import app.tapedeck.ui.common.EngineFailureBanner
import app.tapedeck.ui.common.engineFailure
import app.tapedeck.ui.common.ErrorText
import app.tapedeck.ui.common.MessageHost
import app.tapedeck.ui.common.StatusChip
import app.tapedeck.ui.common.UrlInputRow
import app.tapedeck.ui.common.tapedeckViewModel
import app.tapedeck.ui.common.rememberDownloadGate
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

data class ReviewEntry(val id: Int, val url: String, val title: String, val checked: Boolean)

data class PlaylistReview(val title: String, val entries: List<ReviewEntry>)

data class BookDetailUi(
    val url: String = "",
    val probing: Boolean = false,
    val review: PlaylistReview? = null,
)

internal fun Context.probeFailureText(failure: ProbeResult.Failure): String {
    val detail = failure.detail
    return if (detail.isNullOrBlank()) {
        failure.message
    } else {
        getString(R.string.probe_failed_detail, failure.message, detail)
    }
}

class BookDetailViewModel(private val app: TapedeckApp, private val bookId: Long) : ViewModel() {
    private val repository = app.repository
    private val handledPrefill = MutableStateFlow<String?>(null)

    val book: StateFlow<BookEntity?> = repository.observeBook(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val parts: StateFlow<List<DownloadEntity>> = repository.observeParts(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val uiState = MutableStateFlow(BookDetailUi())
    val ui: StateFlow<BookDetailUi> = uiState.asStateFlow()

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    private val probeId = "probe-${UUID.randomUUID()}"

    override fun onCleared() {
        app.ytDlp.cancelProcess(probeId)
    }

    fun prefill(url: String?) {
        if (url.isNullOrBlank() || handledPrefill.value == url) return
        handledPrefill.value = url
        uiState.update { it.copy(url = url) }
        probe()
    }

    fun setUrl(url: String) = uiState.update { it.copy(url = url) }

    fun probe() {
        if (uiState.value.probing) return
        val url = extractFirstUrl(uiState.value.url)
        if (url == null) {
            messageChannel.trySend(app.getString(R.string.invalid_url))
            return
        }
        uiState.update { it.copy(probing = true) }
        viewModelScope.launch {
            when (val result = app.ytDlp.probe(url, probeId)) {
                is ProbeResult.Single -> {
                    repository.addBookPart(bookId, url, result.title)
                    uiState.update { it.copy(probing = false, url = "") }
                }
                is ProbeResult.Playlist -> {
                    val entries = result.entries.mapIndexed { index, entry ->
                        ReviewEntry(index, entry.url, entry.title, true)
                    }
                    uiState.update {
                        it.copy(probing = false, url = "", review = PlaylistReview(result.title, entries))
                    }
                }
                is ProbeResult.Failure -> {
                    uiState.update { it.copy(probing = false) }
                    messageChannel.trySend(app.probeFailureText(result))
                }
            }
        }
    }

    private fun updateReview(transform: (PlaylistReview) -> PlaylistReview) =
        uiState.update { state -> state.review?.let { state.copy(review = transform(it)) } ?: state }

    fun toggleEntry(id: Int) = updateReview { review ->
        review.copy(entries = review.entries.map { if (it.id == id) it.copy(checked = !it.checked) else it })
    }

    fun setAllEntries(checked: Boolean) = updateReview { review ->
        review.copy(entries = review.entries.map { it.copy(checked = checked) })
    }

    fun moveEntry(id: Int, up: Boolean) = updateReview { review ->
        val list = review.entries.toMutableList()
        val index = list.indexOfFirst { it.id == id }
        val target = if (up) index - 1 else index + 1
        if (index >= 0 && target in list.indices) {
            val entry = list.removeAt(index)
            list.add(target, entry)
        }
        review.copy(entries = list)
    }

    fun dismissReview() = uiState.update { it.copy(review = null) }

    fun confirmReview() {
        val review = uiState.value.review ?: return
        val drafts = review.entries.filter { it.checked }.map { PartDraft(it.url, it.title) }
        uiState.update { it.copy(review = null) }
        viewModelScope.launch { repository.addBookParts(bookId, drafts) }
    }

    fun updateBook(name: String, author: String?) {
        viewModelScope.launch { repository.updateBook(bookId, name, author) }
    }

    fun deleteBook(deleteFiles: Boolean, onDone: () -> Unit) {
        viewModelScope.launch {
            withContext(NonCancellable) { repository.deleteBook(bookId, deleteFiles) }
            onDone()
        }
    }

    fun movePart(partId: Long, up: Boolean) {
        viewModelScope.launch { repository.movePart(partId, up) }
    }

    fun renamePart(partId: Long, name: String) {
        viewModelScope.launch { repository.renamePart(partId, name) }
    }

    fun deletePart(partId: Long) {
        viewModelScope.launch { repository.deletePart(partId, deleteFile = true) }
    }

    fun retryPart(partId: Long) {
        viewModelScope.launch { repository.retry(partId) }
    }

    fun cancelPart(partId: Long) {
        viewModelScope.launch { repository.cancel(partId) }
    }

    fun download() {
        viewModelScope.launch {
            val count = repository.queueBook(bookId)
            messageChannel.trySend(
                if (count > 0) {
                    app.getString(R.string.book_queued_n, count)
                } else {
                    app.getString(R.string.book_nothing_to_download)
                },
            )
        }
    }

    fun retryFailed() {
        viewModelScope.launch {
            val count = repository.retryFailed(bookId)
            if (count > 0) messageChannel.trySend(app.getString(R.string.book_queued_n, count))
        }
    }
}

private val DOWNLOADABLE = setOf(DownloadStatus.DRAFT, DownloadStatus.FAILED, DownloadStatus.CANCELLED)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookDetailRoute(bookId: Long, prefillUrl: String?, onBack: () -> Unit, onDeleted: () -> Unit) {
    val vm = tapedeckViewModel(key = "book-$bookId") { app -> BookDetailViewModel(app, bookId) }
    val book by vm.book.collectAsStateWithLifecycle()
    val parts by vm.parts.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val gate = rememberDownloadGate(snackbar)
    val engineError = engineFailure()

    var showEdit by rememberSaveable { mutableStateOf(false) }
    var showMenu by rememberSaveable { mutableStateOf(false) }
    var showDeleteBook by rememberSaveable { mutableStateOf(false) }
    var renamingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var prefillDone by rememberSaveable(prefillUrl) { mutableStateOf(false) }

    LaunchedEffect(prefillUrl) {
        if (!prefillDone) {
            prefillDone = true
            vm.prefill(prefillUrl)
        }
    }
    MessageHost(vm.messages, snackbar)

    val downloadable = parts.count { it.status in DOWNLOADABLE }
    val anyFailed = parts.any { it.status == DownloadStatus.FAILED }
    val noInsets = WindowInsets(0, 0, 0, 0)

    Scaffold(
        contentWindowInsets = noInsets,
        topBar = {
            TopAppBar(
                windowInsets = noInsets,
                title = { Text(book?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.action_more),
                        )
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.book_menu_delete)) },
                            onClick = {
                                showMenu = false
                                showDeleteBook = true
                            },
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { gate { vm.download() } },
                    enabled = downloadable > 0,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.book_download_n, downloadable)) }
                if (anyFailed) {
                    OutlinedButton(
                        onClick = { gate { vm.retryFailed() } },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.book_retry_failed)) }
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            engineError?.let { failure ->
                item(key = "engine") { EngineFailureBanner(failure) }
            }
            book?.let { header ->
                item(key = "header") { BookHeader(header, onEdit = { showEdit = true }) }
            }
            item(key = "add") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.book_add_part), style = MaterialTheme.typography.titleSmall)
                    UrlInputRow(
                        url = ui.url,
                        onUrlChange = vm::setUrl,
                        actionLabel = stringResource(R.string.book_add_part_button),
                        busy = ui.probing,
                        onAction = vm::probe,
                    )
                    if (ui.probing) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(stringResource(R.string.book_probing), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (parts.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.book_parts_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            }
            itemsIndexed(parts, key = { _, part -> part.id }) { index, part ->
                PartCard(
                    part = part,
                    isFirst = index == 0,
                    isLast = index == parts.lastIndex,
                    onUp = { vm.movePart(part.id, true) },
                    onDown = { vm.movePart(part.id, false) },
                    onRename = { renamingId = part.id },
                    onDelete = { deletingId = part.id },
                    onRetry = { gate { vm.retryPart(part.id) } },
                    onCancel = { vm.cancelPart(part.id) },
                )
            }
        }
    }

    val review = ui.review
    if (review != null) {
        PlaylistReviewSheet(
            review = review,
            onToggle = vm::toggleEntry,
            onSetAll = vm::setAllEntries,
            onMove = vm::moveEntry,
            onDismiss = vm::dismissReview,
            onConfirm = vm::confirmReview,
        )
    }

    val current = book
    if (showEdit && current != null) {
        BookDialog(
            title = stringResource(R.string.edit_book_title),
            confirmLabel = stringResource(R.string.action_save),
            initialName = current.name,
            initialAuthor = current.author.orEmpty(),
            onDismiss = { showEdit = false },
            onConfirm = { name, author ->
                showEdit = false
                vm.updateBook(name, author)
            },
        )
    }

    if (showDeleteBook) {
        DeleteBookDialog(
            name = book?.name.orEmpty(),
            onDismiss = { showDeleteBook = false },
            onConfirm = { deleteFiles ->
                showDeleteBook = false
                vm.deleteBook(deleteFiles, onDeleted)
            },
        )
    }

    parts.firstOrNull { it.id == renamingId }?.let { part ->
        RenameDialog(
            title = stringResource(R.string.part_rename_title),
            initialName = part.displayName,
            onDismiss = { renamingId = null },
            onConfirm = {
                renamingId = null
                vm.renamePart(part.id, it)
            },
        )
    }

    parts.firstOrNull { it.id == deletingId }?.let { part ->
        val messageRes = if (part.status == DownloadStatus.DONE) {
            R.string.part_delete_message
        } else {
            R.string.part_delete_message_no_file
        }
        AlertDialog(
            onDismissRequest = { deletingId = null },
            title = { Text(stringResource(R.string.part_delete_title)) },
            text = { Text(stringResource(messageRes, part.displayName)) },
            confirmButton = {
                TextButton(onClick = {
                    deletingId = null
                    vm.deletePart(part.id)
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deletingId = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun BookHeader(book: BookEntity, onEdit: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(book.name, style = MaterialTheme.typography.titleMedium)
                book.author?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.action_edit))
            }
        }
    }
}

@Composable
private fun PartCard(
    part: DownloadEntity,
    isFirst: Boolean,
    isLast: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.part_number, part.position),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = part.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(part.status)
            }
            DownloadProgress(part)
            ErrorText(part)
            Row(verticalAlignment = Alignment.CenterVertically) {
                SmallIcon(Icons.Filled.ArrowUpward, R.string.action_move_up, enabled = !isFirst, onClick = onUp)
                SmallIcon(Icons.Filled.ArrowDownward, R.string.action_move_down, enabled = !isLast, onClick = onDown)
                SmallIcon(Icons.Filled.Edit, R.string.action_edit, onClick = onRename)
                SmallIcon(Icons.Filled.Delete, R.string.action_delete, onClick = onDelete)
                if (part.status == DownloadStatus.FAILED || part.status == DownloadStatus.CANCELLED) {
                    SmallIcon(Icons.Filled.Refresh, R.string.action_retry, onClick = onRetry)
                }
                if (part.status == DownloadStatus.QUEUED || part.status == DownloadStatus.RUNNING) {
                    SmallIcon(Icons.Filled.Close, R.string.action_cancel_download, onClick = onCancel)
                }
            }
        }
    }
}

@Composable
private fun SmallIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    descriptionRes: Int,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(40.dp)) {
        Icon(icon, contentDescription = stringResource(descriptionRes))
    }
}

@Composable
private fun DeleteBookDialog(name: String, onDismiss: () -> Unit, onConfirm: (deleteFiles: Boolean) -> Unit) {
    var deleteFiles by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_book_title)) },
        text = {
            Column {
                Text(stringResource(R.string.delete_book_message, name))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = deleteFiles, onCheckedChange = { deleteFiles = it })
                    Text(stringResource(R.string.delete_book_files))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(deleteFiles) }) { Text(stringResource(R.string.action_delete)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistReviewSheet(
    review: PlaylistReview,
    onToggle: (Int) -> Unit,
    onSetAll: (Boolean) -> Unit,
    onMove: (Int, Boolean) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val selected = review.entries.count { it.checked }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (review.title.isBlank()) {
                    stringResource(R.string.playlist_review_title)
                } else {
                    stringResource(R.string.playlist_title_format, review.title)
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = selected == review.entries.size,
                    onCheckedChange = onSetAll,
                )
                Text(stringResource(R.string.playlist_select_all), modifier = Modifier.weight(1f))
                Text(
                    stringResource(R.string.playlist_entries_count, review.entries.size),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                itemsIndexed(review.entries, key = { _, entry -> entry.id }) { index, entry ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = entry.checked, onCheckedChange = { onToggle(entry.id) })
                        Text(
                            text = entry.title,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        SmallIcon(
                            Icons.Filled.ArrowUpward,
                            R.string.action_move_up,
                            enabled = index > 0,
                            onClick = { onMove(entry.id, true) },
                        )
                        SmallIcon(
                            Icons.Filled.ArrowDownward,
                            R.string.action_move_down,
                            enabled = index < review.entries.lastIndex,
                            onClick = { onMove(entry.id, false) },
                        )
                    }
                }
            }
            Button(
                onClick = onConfirm,
                enabled = selected > 0,
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            ) { Text(stringResource(R.string.playlist_add_selected, selected)) }
        }
    }
}
