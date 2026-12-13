package app.tapedeck.ui.video

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tapedeck.TapedeckApp
import app.tapedeck.R
import app.tapedeck.data.DownloadEntity
import app.tapedeck.data.VideoDraft
import app.tapedeck.engine.ProbeEntry
import app.tapedeck.engine.ProbeResult
import app.tapedeck.engine.VideoPresets
import app.tapedeck.engine.extractFirstUrl
import app.tapedeck.ui.books.probeFailureText
import app.tapedeck.ui.common.DownloadRow
import app.tapedeck.ui.common.EngineFailureBanner
import app.tapedeck.ui.common.engineFailure
import app.tapedeck.ui.common.MessageHost
import app.tapedeck.ui.common.UrlInputRow
import app.tapedeck.ui.common.tapedeckViewModel
import app.tapedeck.ui.common.rememberDownloadGate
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
import java.util.UUID

data class VideoSingleDraft(val url: String, val title: String, val name: String, val qualities: List<String>)

data class VideoPlaylistDraft(val entries: List<ProbeEntry>)

data class VideoUi(
    val url: String = "",
    val probing: Boolean = false,
    val quality: String = VideoPresets.BEST,
    val single: VideoSingleDraft? = null,
    val playlist: VideoPlaylistDraft? = null,
)

class VideoViewModel(private val app: TapedeckApp) : ViewModel() {
    private val repository = app.repository
    private var handledPrefill: String? = null

    val downloads: StateFlow<List<DownloadEntity>> = repository.observeVideo()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val uiState = MutableStateFlow(VideoUi())
    val ui: StateFlow<VideoUi> = uiState.asStateFlow()

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    private val probeId = "probe-${UUID.randomUUID()}"

    override fun onCleared() {
        app.ytDlp.cancelProcess(probeId)
    }

    fun prefill(url: String?) {
        if (url.isNullOrBlank() || handledPrefill == url) return
        handledPrefill = url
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
        uiState.update {
            it.copy(probing = true, single = null, playlist = null, quality = VideoPresets.BEST)
        }
        viewModelScope.launch {
            when (val result = app.ytDlp.probe(url, probeId)) {
                is ProbeResult.Single -> uiState.update {
                    it.copy(
                        probing = false,
                        single = VideoSingleDraft(
                            url = url,
                            title = result.title,
                            name = result.title,
                            qualities = VideoPresets.availableKeys(result.heights.maxOrNull() ?: 0),
                        ),
                    )
                }
                is ProbeResult.Playlist -> uiState.update {
                    it.copy(probing = false, playlist = VideoPlaylistDraft(result.entries))
                }
                is ProbeResult.Failure -> {
                    uiState.update { it.copy(probing = false) }
                    messageChannel.trySend(app.probeFailureText(result))
                }
            }
        }
    }

    fun setName(name: String) =
        uiState.update { state -> state.copy(single = state.single?.copy(name = name)) }

    fun setQuality(key: String) = uiState.update { it.copy(quality = key) }

    fun downloadSingle() {
        val state = uiState.value
        val single = state.single ?: return
        uiState.update { it.copy(single = null, url = "") }
        viewModelScope.launch {
            val count = repository.queueVideo(
                listOf(VideoDraft(single.url, single.title, single.name)),
                state.quality,
            )
            messageChannel.trySend(app.getString(R.string.video_queued_n, count))
        }
    }

    fun downloadPlaylist() {
        val state = uiState.value
        val playlist = state.playlist ?: return
        uiState.update { it.copy(playlist = null, url = "") }
        viewModelScope.launch {
            val count = repository.queueVideo(
                playlist.entries.map { VideoDraft(it.url, it.title, it.title) },
                state.quality,
            )
            messageChannel.trySend(app.getString(R.string.video_playlist_added, count))
        }
    }

    fun cancel(id: Long) {
        viewModelScope.launch { repository.cancel(id) }
    }

    fun retry(id: Long) {
        viewModelScope.launch { repository.retry(id) }
    }

    fun remove(id: Long) {
        viewModelScope.launch { repository.removeFromList(id) }
    }
}

@Composable
private fun QualityChips(keys: List<String>, selected: String, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.video_quality_label), style = MaterialTheme.typography.labelLarge)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (key in keys) {
                val height = key.toIntOrNull()
                val label = when {
                    key == VideoPresets.BEST -> stringResource(R.string.video_quality_best)
                    key == VideoPresets.AUDIO -> stringResource(R.string.video_quality_audio)
                    height != null -> stringResource(R.string.video_quality_height, height)
                    else -> key
                }
                FilterChip(
                    selected = key == selected,
                    onClick = { onSelect(key) },
                    label = { Text(label) },
                )
            }
        }
    }
}

@Composable
fun VideoRoute(prefillUrl: String?) {
    val vm = tapedeckViewModel(key = "video") { app -> VideoViewModel(app) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val gate = rememberDownloadGate(snackbar)
    val engineError = engineFailure()
    var prefillDone by rememberSaveable(prefillUrl) { mutableStateOf(false) }

    LaunchedEffect(prefillUrl) {
        if (!prefillDone) {
            prefillDone = true
            vm.prefill(prefillUrl)
        }
    }
    MessageHost(vm.messages, snackbar)

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            engineError?.let { failure ->
                item(key = "engine") { EngineFailureBanner(failure) }
            }
            item(key = "url") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    UrlInputRow(
                        url = ui.url,
                        onUrlChange = vm::setUrl,
                        actionLabel = stringResource(R.string.action_find),
                        busy = ui.probing,
                        onAction = vm::probe,
                    )
                    if (ui.probing) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            ui.single?.let { single ->
                item(key = "single") {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = single.name,
                                onValueChange = vm::setName,
                                label = { Text(stringResource(R.string.field_name)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            QualityChips(single.qualities, ui.quality, vm::setQuality)
                            Button(
                                onClick = { gate { vm.downloadSingle() } },
                                enabled = single.name.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.action_download)) }
                        }
                    }
                }
            }
            ui.playlist?.let { playlist ->
                item(key = "playlist") {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                stringResource(R.string.video_playlist_found, playlist.entries.size),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            QualityChips(VideoPresets.availableKeys(null), ui.quality, vm::setQuality)
                            Button(
                                onClick = { gate { vm.downloadPlaylist() } },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.video_download_all, playlist.entries.size)) }
                        }
                    }
                }
            }
            item(key = "list-title") {
                Text(
                    stringResource(R.string.video_list_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (downloads.isEmpty()) {
                item(key = "empty") {
                    Text(stringResource(R.string.video_empty), style = MaterialTheme.typography.bodyMedium)
                }
            }
            items(downloads, key = { "dl-${it.id}" }) { item ->
                DownloadRow(
                    item = item,
                    onCancel = { vm.cancel(item.id) },
                    onRetry = { gate { vm.retry(item.id) } },
                    onRemove = { vm.remove(item.id) },
                )
            }
        }
        SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    }
}
