package app.tapedeck.ui.flow

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tapedeck.R
import app.tapedeck.ui.common.MessageHost
import app.tapedeck.ui.common.rememberDownloadGate
import app.tapedeck.ui.common.tapedeckViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewDownloadRoute(
    url: String?,
    bookId: Long?,
    snackbar: SnackbarHostState,
    onClose: () -> Unit,
    onQueued: () -> Unit,
) {
    val vm = tapedeckViewModel(key = "flow") { app -> NewDownloadViewModel(app, url, bookId) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val books by vm.books.collectAsStateWithLifecycle()
    val gate = rememberDownloadGate(snackbar)
    MessageHost(vm.messages, snackbar)
    val currentOnQueued by rememberUpdatedState(onQueued)
    LaunchedEffect(vm) { vm.queued.collect { currentOnQueued() } }
    BackHandler(enabled = ui.type != null) { vm.toStep1() }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.flow_title)) },
            navigationIcon = {
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_close))
                }
            },
        )
        val type = ui.type
        if (type == null) {
            TypePicker(sharedUrl = ui.sharedUrl, onPick = vm::pickType)
        } else {
            val enabled = when (type) {
                FlowType.BOOK -> ui.book.canSubmit
                FlowType.MUSIC -> ui.music.canSubmit
                FlowType.VIDEO -> ui.video.canSubmit
            }
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "type") { TypeHeader(type, onChange = vm::toStep1) }
                when (type) {
                    FlowType.BOOK -> bookForm(ui.book, books, vm)
                    FlowType.MUSIC -> musicForm(ui.music, vm)
                    FlowType.VIDEO -> videoForm(ui.video, vm)
                }
            }
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Button(
                    onClick = { gate { vm.submit() } },
                    enabled = enabled && !ui.submitting,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(submitLabel(ui, type)) }
            }
        }
    }
}

@Composable
private fun submitLabel(ui: FlowUi, type: FlowType): String = when (type) {
    FlowType.BOOK -> {
        val count = ui.book.partCount
        if (count == 0) {
            stringResource(R.string.action_download)
        } else {
            pluralStringResource(R.plurals.flow_download_parts, count, count)
        }
    }
    FlowType.MUSIC -> {
        val playlist = ui.music.playlist
        if (ui.music.mode == MusicMode.PLAYLIST && playlist.items != null) {
            stringResource(R.string.flow_download_selected, playlist.selectedCount)
        } else {
            stringResource(R.string.action_download)
        }
    }
    FlowType.VIDEO -> ui.video.playlist?.let { stringResource(R.string.video_download_all, it.size) }
        ?: stringResource(R.string.action_download)
}

private fun typeIcon(type: FlowType): ImageVector = when (type) {
    FlowType.BOOK -> Icons.Filled.Book
    FlowType.MUSIC -> Icons.Filled.MusicNote
    FlowType.VIDEO -> Icons.Filled.Videocam
}

private fun typeName(type: FlowType): Int = when (type) {
    FlowType.BOOK -> R.string.flow_type_book
    FlowType.MUSIC -> R.string.flow_type_music
    FlowType.VIDEO -> R.string.flow_type_video
}

private fun typeHint(type: FlowType): Int = when (type) {
    FlowType.BOOK -> R.string.flow_type_book_hint
    FlowType.MUSIC -> R.string.flow_type_music_hint
    FlowType.VIDEO -> R.string.flow_type_video_hint
}

@Composable
private fun TypePicker(sharedUrl: String?, onPick: (FlowType) -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (sharedUrl != null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Filled.Link, contentDescription = null)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.flow_shared_link), style = MaterialTheme.typography.labelLarge)
                        Text(
                            sharedUrl,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Text(
            stringResource(R.string.flow_what),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
        )
        for (type in FlowType.entries) {
            Card(onClick = { onPick(type) }, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    TypeTile(type, size = 48)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(typeName(type)), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(typeHint(type)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.Filled.ChevronRight, contentDescription = null)
                }
            }
        }
    }
}

@Composable
private fun TypeTile(type: FlowType, size: Int) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.size(size.dp),
    ) {
        Icon(typeIcon(type), contentDescription = null, modifier = Modifier.padding((size / 4).dp))
    }
}

@Composable
private fun TypeHeader(type: FlowType, onChange: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TypeTile(type, size = 32)
        Text(
            stringResource(typeName(type)),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onChange) { Text(stringResource(R.string.flow_change)) }
    }
}

@Composable
internal fun ProbingIndicator() {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.book_probing), style = MaterialTheme.typography.bodySmall)
    }
}

internal fun LazyListScope.probingItem(key: String, probing: Boolean) {
    if (probing) item(key = key) { ProbingIndicator() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareNoUrlRoute(onClose: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.flow_title)) },
            navigationIcon = {
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_close))
                }
            },
        )
        Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.share_no_url), style = MaterialTheme.typography.bodyLarge)
            Button(onClick = onClose) { Text(stringResource(R.string.action_close)) }
        }
    }
}
