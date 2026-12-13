package app.tapedeck.ui.history

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tapedeck.R
import app.tapedeck.TapedeckApp
import app.tapedeck.data.BookHistory
import app.tapedeck.data.DownloadEntity
import app.tapedeck.data.DownloadStatus
import app.tapedeck.data.HistoryEntry
import app.tapedeck.data.HistoryFilter
import app.tapedeck.data.buildHistory
import app.tapedeck.storage.FileTypes
import app.tapedeck.ui.activity.KindIcon
import app.tapedeck.ui.activity.kindIcon
import app.tapedeck.ui.common.dayLabel
import app.tapedeck.ui.common.rememberDownloadGate
import app.tapedeck.ui.common.sizeLabel
import app.tapedeck.ui.common.tapedeckViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HistoryUi(val entries: List<HistoryEntry>, val nothingAtAll: Boolean)

class HistoryViewModel(app: TapedeckApp) : ViewModel() {
    private val repository = app.repository
    private val filterState = MutableStateFlow(HistoryFilter.ALL)

    val filter: StateFlow<HistoryFilter> = filterState.asStateFlow()

    val ui: StateFlow<HistoryUi> = combine(
        repository.observeLooseHistory(),
        repository.observeBookHistory(),
        filterState,
    ) { items, books, filter ->
        HistoryUi(buildHistory(items, books, filter), nothingAtAll = items.isEmpty() && books.isEmpty())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUi(emptyList(), nothingAtAll = true))

    fun setFilter(filter: HistoryFilter) {
        filterState.value = filter
    }

    fun retry(id: Long, onQueued: () -> Unit) {
        viewModelScope.launch { if (repository.retry(id)) onQueued() }
    }

    fun remove(id: Long) {
        viewModelScope.launch { repository.removeFromList(id) }
    }

    fun deleteFile(id: Long, onResult: (deleted: Boolean) -> Unit) {
        viewModelScope.launch { onResult(repository.deleteDownload(id, deleteFile = true)) }
    }
}

private fun Context.openFile(item: DownloadEntity): Boolean {
    val uri = item.outputUri?.let(Uri::parse) ?: return false
    val view = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, FileTypes.mimeFor(item.outputFileName.orEmpty()))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    if (view.resolveActivity(packageManager) == null) return false
    return try {
        startActivity(Intent.createChooser(view, null))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

private fun Context.shareFile(item: DownloadEntity): Boolean {
    val uri = item.outputUri?.let(Uri::parse) ?: return false
    val send = Intent(Intent.ACTION_SEND)
        .setType(FileTypes.mimeFor(item.outputFileName.orEmpty()))
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return try {
        startActivity(Intent.createChooser(send, null))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryRoute(snackbar: SnackbarHostState, onOpenBook: (Long) -> Unit) {
    val vm = tapedeckViewModel(key = "history") { app -> HistoryViewModel(app) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val gate = rememberDownloadGate(snackbar)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val queuedMessage = stringResource(R.string.flow_queued)
    val removedMessage = stringResource(R.string.history_removed)
    val deletedMessage = stringResource(R.string.history_deleted)
    val deleteFailedMessage = stringResource(R.string.history_delete_failed)
    val cannotOpenMessage = stringResource(R.string.history_cannot_open)
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }

    fun message(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.history_title)) })
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 8.dp),
        ) {
            items(HistoryFilter.entries) { option ->
                FilterChip(
                    selected = option == filter,
                    onClick = { vm.setFilter(option) },
                    label = { Text(stringResource(filterLabel(option))) },
                )
            }
        }
        if (ui.entries.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(if (ui.nothingAtAll) R.string.history_empty else R.string.history_empty_filter),
                    style = MaterialTheme.typography.titleLarge,
                )
                if (ui.nothingAtAll) {
                    Text(
                        stringResource(R.string.history_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(ui.entries, key = { entry ->
                    when (entry) {
                        is HistoryEntry.Book -> "book-${entry.book.id}"
                        is HistoryEntry.Item -> "item-${entry.item.id}"
                    }
                }) { entry ->
                    when (entry) {
                        is HistoryEntry.Book -> BookCard(entry.book, onClick = { onOpenBook(entry.book.id) })
                        is HistoryEntry.Item -> ItemCard(
                            item = entry.item,
                            onRetry = {
                                gate { vm.retry(entry.item.id) { message(queuedMessage) } }
                            },
                            onOpen = { if (!context.openFile(entry.item)) message(cannotOpenMessage) },
                            onShare = { if (!context.shareFile(entry.item)) message(cannotOpenMessage) },
                            onRemove = {
                                vm.remove(entry.item.id)
                                message(removedMessage)
                            },
                            onDeleteFile = { deletingId = entry.item.id },
                        )
                    }
                }
            }
        }
    }

    val deleting = ui.entries.filterIsInstance<HistoryEntry.Item>().firstOrNull { it.item.id == deletingId }?.item
    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { deletingId = null },
            title = { Text(stringResource(R.string.history_delete_title)) },
            text = { Text(stringResource(R.string.history_delete_message, deleting.displayName)) },
            confirmButton = {
                TextButton(onClick = {
                    deletingId = null
                    vm.deleteFile(deleting.id) { deleted ->
                        message(if (deleted) deletedMessage else deleteFailedMessage)
                    }
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deletingId = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

private fun filterLabel(filter: HistoryFilter): Int = when (filter) {
    HistoryFilter.ALL -> R.string.history_filter_all
    HistoryFilter.BOOKS -> R.string.history_filter_books
    HistoryFilter.MUSIC -> R.string.history_filter_music
    HistoryFilter.VIDEO -> R.string.history_filter_video
}

@Composable
private fun BookCard(book: BookHistory, onClick: () -> Unit) {
    val count = if (book.done == book.total && book.total > 0) {
        pluralStringResource(R.plurals.parts_count, book.total, book.total)
    } else {
        stringResource(
            R.string.history_book_partial,
            book.done,
            pluralStringResource(R.plurals.parts_count, book.total, book.total),
        )
    }
    val sub = listOfNotNull(
        count,
        book.sizeBytes.takeIf { it > 0 }?.let { sizeLabel(it) },
        dayLabel(book.lastCompletedAt),
    ).joinToString(" · ")
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Filled.Book, contentDescription = null, modifier = Modifier.padding(11.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    book.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                book.author?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Text(
                    sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Filled.ChevronRight, contentDescription = null)
        }
    }
}

@Composable
private fun ItemCard(
    item: DownloadEntity,
    onRetry: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onRemove: () -> Unit,
    onDeleteFile: () -> Unit,
) {
    val cancelled = item.status == DownloadStatus.CANCELLED
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val sub = if (cancelled) {
        stringResource(R.string.status_cancelled)
    } else {
        listOfNotNull(
            item.fileSizeBytes?.let { sizeLabel(it) },
            dayLabel(item.completedAt ?: item.createdAt),
        ).joinToString(" · ")
    }
    Card(
        modifier = Modifier.fillMaxWidth().alpha(if (cancelled) 0.6f else 1f),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KindIcon(kindIcon(item.kind), error = false)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    item.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (cancelled) TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.action_more))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                if (!cancelled) {
                    MenuItem(R.string.history_open, Icons.AutoMirrored.Filled.OpenInNew) {
                        menuOpen = false
                        onOpen()
                    }
                    MenuItem(R.string.history_share, Icons.Filled.Share) {
                        menuOpen = false
                        onShare()
                    }
                }
                MenuItem(R.string.history_remove, Icons.Filled.Close) {
                    menuOpen = false
                    onRemove()
                }
                if (!cancelled) {
                    MenuItem(R.string.history_delete_file, Icons.Filled.Delete) {
                        menuOpen = false
                        onDeleteFile()
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuItem(labelRes: Int, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(labelRes)) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        onClick = onClick,
    )
}
