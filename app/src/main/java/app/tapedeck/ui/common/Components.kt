package app.tapedeck.ui.common

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tapedeck.R
import app.tapedeck.data.DownloadEntity
import app.tapedeck.data.DownloadStatus
import kotlinx.coroutines.flow.Flow
import androidx.compose.runtime.getValue

fun Context.readClipboardText(): String? {
    val manager = getSystemService(ClipboardManager::class.java) ?: return null
    val clip = manager.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(this)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
}

@Composable
fun UrlInputRow(
    url: String,
    onUrlChange: (String) -> Unit,
    actionLabel: String,
    busy: Boolean,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = url,
            onValueChange = onUrlChange,
            modifier = Modifier.weight(1f),
            label = { Text(stringResource(R.string.field_url)) },
            singleLine = true,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (!busy && url.isNotBlank()) onAction() }),
            trailingIcon = {
                IconButton(
                    enabled = !busy,
                    onClick = { context.readClipboardText()?.let(onUrlChange) },
                ) {
                    Icon(
                        Icons.Filled.ContentPaste,
                        contentDescription = stringResource(R.string.action_paste),
                    )
                }
            },
        )
        Button(onClick = onAction, enabled = !busy && url.isNotBlank()) { Text(actionLabel) }
    }
}

@Composable
fun MessageHost(messages: Flow<String>, state: SnackbarHostState) {
    LaunchedEffect(messages) {
        messages.collect { state.showSnackbar(it) }
    }
}

@Composable
fun engineFailure(): String? {
    val app = LocalContext.current.tapedeckApp
    val failure by app.engineFailure.collectAsStateWithLifecycle()
    return failure
}

@Composable
fun EngineFailureBanner(failure: String, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.settings_engine_failed, failure),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
        modifier = modifier,
    )
}

@Composable
fun statusLabel(status: DownloadStatus): String = stringResource(
    when (status) {
        DownloadStatus.DRAFT -> R.string.status_draft
        DownloadStatus.QUEUED -> R.string.status_queued
        DownloadStatus.RUNNING -> R.string.status_running
        DownloadStatus.DONE -> R.string.status_done
        DownloadStatus.FAILED -> R.string.status_failed
        DownloadStatus.CANCELLED -> R.string.status_cancelled
    },
)

@Composable
fun Badge(text: String, error: Boolean = false, active: Boolean = false, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val container = when {
        error -> scheme.errorContainer
        active -> scheme.primaryContainer
        else -> scheme.surfaceVariant
    }
    val content = when {
        error -> scheme.onErrorContainer
        active -> scheme.onPrimaryContainer
        else -> scheme.onSurfaceVariant
    }
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(8.dp), modifier = modifier) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun StatusChip(status: DownloadStatus, modifier: Modifier = Modifier) {
    Badge(
        text = statusLabel(status),
        error = status == DownloadStatus.FAILED,
        active = status == DownloadStatus.RUNNING || status == DownloadStatus.QUEUED,
        modifier = modifier,
    )
}

private fun formatEta(seconds: Long): String {
    val minutes = seconds / 60
    val rest = seconds % 60
    return "$minutes:${rest.toString().padStart(2, '0')}"
}

@Composable
fun DownloadProgress(item: DownloadEntity, modifier: Modifier = Modifier) {
    if (item.status != DownloadStatus.RUNNING) return
    val percent = item.progress.toInt().coerceIn(0, 100)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LinearProgressIndicator(
            progress = { (item.progress / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
        )
        val eta = item.etaSeconds
        Text(
            text = if (eta != null) {
                stringResource(R.string.progress_percent_eta, percent, formatEta(eta))
            } else {
                stringResource(R.string.progress_percent, percent)
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
fun ErrorText(item: DownloadEntity, modifier: Modifier = Modifier) {
    val error = item.error
    if (item.status == DownloadStatus.FAILED && !error.isNullOrBlank()) {
        Text(
            text = error,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
    }
}

@Composable
fun DownloadRow(
    item: DownloadEntity,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(item.status)
            }
            DownloadProgress(item)
            ErrorText(item)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.status == DownloadStatus.QUEUED || item.status == DownloadStatus.RUNNING) {
                    IconButton(onClick = onCancel) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.action_cancel_download),
                        )
                    }
                }
                if (item.status == DownloadStatus.FAILED || item.status == DownloadStatus.CANCELLED) {
                    IconButton(onClick = onRetry) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.action_retry),
                        )
                    }
                }
                TextButton(onClick = onRemove) { Text(stringResource(R.string.action_remove_from_list)) }
            }
        }
    }
}
