package app.tapedeck.ui.books

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tapedeck.R
import app.tapedeck.TapedeckApp
import app.tapedeck.data.BookEntity
import app.tapedeck.data.DownloadEntity
import app.tapedeck.data.DownloadStatus
import app.tapedeck.ui.common.DownloadProgress
import app.tapedeck.ui.common.EngineFailureBanner
import app.tapedeck.ui.common.ErrorText
import app.tapedeck.ui.common.StatusChip
import app.tapedeck.ui.common.dayLabel
import app.tapedeck.ui.common.engineFailure
import app.tapedeck.ui.common.rememberDownloadGate
import app.tapedeck.ui.common.sizeLabel
import app.tapedeck.ui.common.tapedeckViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BookDetailViewModel(app: TapedeckApp, private val bookId: Long) : ViewModel() {
    private val repository = app.repository

    val book: StateFlow<BookEntity?> = repository.observeBook(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val parts: StateFlow<List<DownloadEntity>> = repository.observeParts(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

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

    fun deletePart(partId: Long, onFailed: () -> Unit) {
        viewModelScope.launch { if (!repository.deleteDownload(partId, deleteFile = true)) onFailed() }
    }

    fun retryPart(partId: Long) {
        viewModelScope.launch { repository.retry(partId) }
    }

    fun cancelPart(partId: Long) {
        viewModelScope.launch { repository.cancel(partId) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookDetailRoute(
    bookId: Long,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onAddParts: () -> Unit,
    onDeleted: () -> Unit,
) {
    val vm = tapedeckViewModel(key = "book-$bookId") { app -> BookDetailViewModel(app, bookId) }
    val book by vm.book.collectAsStateWithLifecycle()
    val parts by vm.parts.collectAsStateWithLifecycle()
    val gate = rememberDownloadGate(snackbar)
    val scope = rememberCoroutineScope()
    val deleteFailedMessage = stringResource(R.string.history_delete_failed)
    val engineError = engineFailure()

    var showEdit by rememberSaveable { mutableStateOf(false) }
    var showMenu by rememberSaveable { mutableStateOf(false) }
    var showDeleteBook by rememberSaveable { mutableStateOf(false) }
    var renamingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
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
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.action_more))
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
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            engineError?.let { failure ->
                item(key = "engine") { EngineFailureBanner(failure) }
            }
            book?.let { header ->
                item(key = "header") { BookHeader(header, onEdit = { showEdit = true }) }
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
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Button(onClick = onAddParts, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.book_add_parts))
            }
        }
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
                    vm.deletePart(part.id) { scope.launch { snackbar.showSnackbar(deleteFailedMessage) } }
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
            if (part.status == DownloadStatus.DONE) {
                val details = listOfNotNull(
                    part.fileSizeBytes?.let { sizeLabel(it) },
                    part.completedAt?.let { dayLabel(it) },
                ).joinToString(" · ")
                if (details.isNotEmpty()) {
                    Text(
                        details,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            DownloadProgress(part)
            ErrorText(part)
            Row(verticalAlignment = Alignment.CenterVertically) {
                SmallIcon(Icons.Filled.ArrowUpward, R.string.action_move_up, enabled = !isFirst, onClick = onUp)
                SmallIcon(Icons.Filled.ArrowDownward, R.string.action_move_down, enabled = !isLast, onClick = onDown)
                SmallIcon(Icons.Filled.Edit, R.string.action_edit, onClick = onRename)
                SmallIcon(Icons.Filled.Delete, R.string.action_delete, onClick = onDelete)
                if (part.status == DownloadStatus.QUEUED || part.status == DownloadStatus.RUNNING) {
                    SmallIcon(Icons.Filled.Close, R.string.action_cancel_download, onClick = onCancel)
                }
                if (part.status == DownloadStatus.FAILED || part.status == DownloadStatus.CANCELLED) {
                    Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onRetry) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.action_retry), modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallIcon(
    icon: ImageVector,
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
