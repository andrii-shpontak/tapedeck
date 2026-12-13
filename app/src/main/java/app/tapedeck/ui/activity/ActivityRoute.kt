package app.tapedeck.ui.activity

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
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
import app.tapedeck.data.ActivityEntry
import app.tapedeck.data.ActivitySection
import app.tapedeck.data.DownloadEntity
import app.tapedeck.data.DownloadKind
import app.tapedeck.data.DownloadStatus
import app.tapedeck.data.buildActivity
import app.tapedeck.ui.common.CassetteIcon
import app.tapedeck.ui.common.DownloadProgress
import app.tapedeck.ui.common.EngineFailureBanner
import app.tapedeck.ui.common.ErrorText
import app.tapedeck.ui.common.engineFailure
import app.tapedeck.ui.common.rememberDownloadGate
import app.tapedeck.ui.common.tapedeckViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ActivityViewModel(app: TapedeckApp) : ViewModel() {
    private val repository = app.repository

    val sections: StateFlow<List<ActivitySection>> = combine(
        repository.observeActivity(),
        repository.observeBookSummaries(),
    ) { items, books -> buildActivity(items, books) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun cancel(id: Long) {
        viewModelScope.launch { repository.cancel(id) }
    }

    fun retry(id: Long) {
        viewModelScope.launch { repository.retry(id) }
    }

    fun remove(id: Long) {
        viewModelScope.launch { repository.removeFromList(id) }
    }

    fun retryAllFailed(onQueued: () -> Unit) {
        viewModelScope.launch { if (repository.retryAllFailed() > 0) onQueued() }
    }
}

private val collapsedSaver = listSaver<SnapshotStateList<String>, String>(
    save = { it.toList() },
    restore = { it.toMutableStateList() },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityRoute(snackbar: SnackbarHostState) {
    val vm = tapedeckViewModel(key = "activity") { app -> ActivityViewModel(app) }
    val sections by vm.sections.collectAsStateWithLifecycle()
    val engineError = engineFailure()
    val gate = rememberDownloadGate(snackbar)
    val scope = rememberCoroutineScope()
    val queuedMessage = stringResource(R.string.flow_queued)
    val collapsed = rememberSaveable(saver = collapsedSaver) { mutableStateListOf<String>() }
    val hasFailed = sections.any { it.status == DownloadStatus.FAILED }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.activity_title)) },
            actions = {
                if (hasFailed) {
                    TextButton(onClick = {
                        gate {
                            vm.retryAllFailed { scope.launch { snackbar.showSnackbar(queuedMessage) } }
                        }
                    }) { Text(stringResource(R.string.activity_retry_all)) }
                }
            },
        )
        if (sections.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                engineError?.let { EngineFailureBanner(it) }
                Text(stringResource(R.string.activity_empty), style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(R.string.activity_empty_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                engineError?.let { failure ->
                    item(key = "engine") { EngineFailureBanner(failure) }
                }
                for (section in sections) {
                    item(key = "header-${section.status}") { SectionHeader(section) }
                    items(section.entries, key = { entry -> entryKey(section.status, entry) }) { entry ->
                        when (entry) {
                            is ActivityEntry.Single -> Card(modifier = Modifier.fillMaxWidth()) {
                                ActivityItemRow(
                                    item = entry.item,
                                    inGroup = false,
                                    onCancel = { vm.cancel(entry.item.id) },
                                    onRetry = { gate { vm.retry(entry.item.id) } },
                                    onRemove = { vm.remove(entry.item.id) },
                                )
                            }
                            is ActivityEntry.Group -> {
                                val key = "${section.status}:${entry.bookId}"
                                BookGroup(
                                    group = entry,
                                    expanded = key !in collapsed,
                                    onToggle = { if (key in collapsed) collapsed.remove(key) else collapsed.add(key) },
                                    onCancel = vm::cancel,
                                    onRetry = { id -> gate { vm.retry(id) } },
                                    onRemove = vm::remove,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun entryKey(status: DownloadStatus, entry: ActivityEntry): String = when (entry) {
    is ActivityEntry.Single -> "item-${entry.item.id}"
    is ActivityEntry.Group -> "group-$status-${entry.bookId}"
}

@Composable
private fun SectionHeader(section: ActivitySection) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(
                when (section.status) {
                    DownloadStatus.RUNNING -> R.string.activity_section_running
                    DownloadStatus.QUEUED -> R.string.activity_section_queued
                    else -> R.string.activity_section_failed
                },
            ),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = section.count.toString(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BookGroup(
    group: ActivityEntry.Group,
    expanded: Boolean,
    onToggle: () -> Unit,
    onCancel: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onRemove: (Long) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (group.items.any { it.status == DownloadStatus.RUNNING }) CassetteIcon() else KindIcon(Icons.Filled.Book, error = false)
            Text(
                text = stringResource(R.string.activity_group_title, group.name, group.done, group.total),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null,
            )
        }
        if (expanded) {
            for (item in group.items) {
                ActivityItemRow(
                    item = item,
                    inGroup = true,
                    onCancel = { onCancel(item.id) },
                    onRetry = { onRetry(item.id) },
                    onRemove = { onRemove(item.id) },
                )
            }
        }
    }
}

@Composable
private fun ActivityItemRow(
    item: DownloadEntity,
    inGroup: Boolean,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
) {
    val failed = item.status == DownloadStatus.FAILED
    Row(
        modifier = Modifier.fillMaxWidth().padding(
            start = if (inGroup) 68.dp else 16.dp,
            end = if (failed) 16.dp else 4.dp,
            top = 8.dp,
            bottom = 8.dp,
        ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!inGroup) {
            if (item.status == DownloadStatus.RUNNING) CassetteIcon() else KindIcon(kindIcon(item.kind), error = failed)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = item.displayName,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            DownloadProgress(item)
            ErrorText(item)
            if (failed) {
                Row {
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                    TextButton(onClick = onRemove) { Text(stringResource(R.string.action_remove)) }
                }
            }
        }
        if (!failed) {
            IconButton(onClick = onCancel) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_cancel_download))
            }
        }
    }
}

@Composable
internal fun KindIcon(icon: ImageVector, error: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (error) scheme.errorContainer else scheme.secondaryContainer,
        contentColor = if (error) scheme.onErrorContainer else scheme.onSecondaryContainer,
        modifier = Modifier.size(40.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
        }
    }
}

internal fun kindIcon(kind: DownloadKind): ImageVector = when (kind) {
    DownloadKind.BOOK_PART -> Icons.Filled.Book
    DownloadKind.MUSIC -> Icons.Filled.MusicNote
    DownloadKind.VIDEO -> Icons.Filled.Videocam
}
