package app.tapedeck.ui.common

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tapedeck.R
import app.tapedeck.data.DownloadEntity
import app.tapedeck.data.DownloadStatus
import app.tapedeck.engine.SegmentFill
import app.tapedeck.engine.StageProgress
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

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

@Composable
fun DownloadProgress(item: DownloadEntity, modifier: Modifier = Modifier) {
    if (item.status != DownloadStatus.RUNNING) return
    val format = item.audioFormat ?: item.videoFormat?.audioFormat
    val line = StageProgress.line(item.stage, format, item.progress, item.etaSeconds)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SegmentedProgress(StageProgress.segments(line), Modifier.fillMaxWidth())
        Text(
            text = LocalContext.current.resources.stageText(line, withEta = true),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun SegmentedProgress(segments: List<SegmentFill>, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.secondaryContainer
    val fill = MaterialTheme.colorScheme.primary
    val sliding = if (segments.any { it == SegmentFill.Indeterminate } && animationsEnabled()) {
        rememberInfiniteTransition(label = "stage").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 1600, easing = FastOutSlowInEasing)),
            label = "slide",
        ).value
    } else {
        STATIC_SLIDE
    }
    Row(modifier = modifier.height(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (segment in segments) {
            Canvas(Modifier.weight(1f).fillMaxHeight()) {
                val corner = CornerRadius(size.height / 2)
                drawRoundRect(track, cornerRadius = corner)
                when (segment) {
                    SegmentFill.Empty -> Unit
                    SegmentFill.Full -> drawRoundRect(fill, cornerRadius = corner)
                    is SegmentFill.Partial ->
                        drawRoundRect(fill, size = Size(size.width * segment.fraction, size.height), cornerRadius = corner)
                    SegmentFill.Indeterminate -> {
                        val width = size.width * SLIDE_WIDTH
                        clipRect {
                            drawRoundRect(
                                fill,
                                topLeft = Offset(-width + (size.width + width) * sliding, 0f),
                                size = Size(width, size.height),
                                cornerRadius = corner,
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val SLIDE_WIDTH = 0.4f
// Places the bar at 30% of the segment, as the preview does when animations are off.
private const val STATIC_SLIDE = 0.5f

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
fun sizeLabel(bytes: Long): String {
    val size = sizeText(bytes)
    return stringResource(if (size.gigabytes) R.string.size_gb else R.string.size_mb, size.number)
}

@Composable
fun dayLabel(millis: Long): String {
    val zone = ZoneId.systemDefault()
    val days = daysAgo(System.currentTimeMillis(), millis, zone)
    return when {
        days <= 0 -> stringResource(R.string.history_today)
        days == 1L -> stringResource(R.string.history_yesterday)
        else -> DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("uk"))
            .format(Instant.ofEpochMilli(millis).atZone(zone))
    }
}
