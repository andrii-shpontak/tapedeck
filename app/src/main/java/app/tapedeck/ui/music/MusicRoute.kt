package app.tapedeck.ui.music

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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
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
import app.tapedeck.data.MusicDraft
import app.tapedeck.engine.ProbeResult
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

data class MusicSingleDraft(val url: String, val title: String, val name: String, val artist: String)

data class MusicItemDraft(val id: Int, val url: String, val title: String, val name: String, val checked: Boolean)

data class MusicPlaylistDraft(val folder: String, val items: List<MusicItemDraft>)

data class MusicUi(
    val url: String = "",
    val probing: Boolean = false,
    val single: MusicSingleDraft? = null,
    val playlist: MusicPlaylistDraft? = null,
)

class MusicViewModel(private val app: TapedeckApp) : ViewModel() {
    private val repository = app.repository
    private var handledPrefill: String? = null

    val downloads: StateFlow<List<DownloadEntity>> = repository.observeMusic()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val uiState = MutableStateFlow(MusicUi())
    val ui: StateFlow<MusicUi> = uiState.asStateFlow()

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
        uiState.update { it.copy(probing = true, single = null, playlist = null) }
        viewModelScope.launch {
            when (val result = app.ytDlp.probe(url, probeId)) {
                is ProbeResult.Single -> uiState.update {
                    it.copy(
                        probing = false,
                        single = MusicSingleDraft(url, result.title, result.title, ""),
                    )
                }
                is ProbeResult.Playlist -> uiState.update {
                    it.copy(
                        probing = false,
                        playlist = MusicPlaylistDraft(
                            folder = result.title,
                            items = result.entries.mapIndexed { index, entry ->
                                MusicItemDraft(index, entry.url, entry.title, entry.title, true)
                            },
                        ),
                    )
                }
                is ProbeResult.Failure -> {
                    uiState.update { it.copy(probing = false) }
                    messageChannel.trySend(app.probeFailureText(result))
                }
            }
        }
    }

    fun setSingleName(name: String) =
        uiState.update { state -> state.copy(single = state.single?.copy(name = name)) }

    fun setSingleArtist(artist: String) =
        uiState.update { state -> state.copy(single = state.single?.copy(artist = artist)) }

    fun setFolder(folder: String) =
        uiState.update { state -> state.copy(playlist = state.playlist?.copy(folder = folder)) }

    private fun updateItem(id: Int, transform: (MusicItemDraft) -> MusicItemDraft) =
        uiState.update { state ->
            val playlist = state.playlist ?: return@update state
            state.copy(
                playlist = playlist.copy(items = playlist.items.map { if (it.id == id) transform(it) else it }),
            )
        }

    fun setItemName(id: Int, name: String) = updateItem(id) { it.copy(name = name) }

    fun toggleItem(id: Int) = updateItem(id) { it.copy(checked = !it.checked) }

    fun downloadSingle() {
        val single = uiState.value.single ?: return
        uiState.update { it.copy(single = null, url = "") }
        viewModelScope.launch {
            val draft = MusicDraft(
                url = single.url,
                sourceTitle = single.title,
                displayName = single.name,
                artist = single.artist.ifBlank { null },
            )
            val count = repository.queueMusic(listOf(draft), null)
            messageChannel.trySend(app.getString(R.string.music_queued_n, count))
        }
    }

    fun downloadPlaylist() {
        val playlist = uiState.value.playlist ?: return
        val drafts = playlist.items.filter { it.checked }.map {
            MusicDraft(url = it.url, sourceTitle = it.title, displayName = it.name)
        }
        uiState.update { it.copy(playlist = null, url = "") }
        viewModelScope.launch {
            val count = repository.queueMusic(drafts, playlist.folder)
            messageChannel.trySend(app.getString(R.string.music_queued_n, count))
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
fun MusicRoute(prefillUrl: String?) {
    val vm = tapedeckViewModel(key = "music") { app -> MusicViewModel(app) }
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
                        actionLabel = stringResource(R.string.music_find),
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
                                onValueChange = vm::setSingleName,
                                label = { Text(stringResource(R.string.field_name)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = single.artist,
                                onValueChange = vm::setSingleArtist,
                                label = { Text(stringResource(R.string.field_artist_optional)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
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
                val selected = playlist.items.count { it.checked }
                item(key = "folder") {
                    OutlinedTextField(
                        value = playlist.folder,
                        onValueChange = vm::setFolder,
                        label = { Text(stringResource(R.string.field_folder_optional)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                items(playlist.items, key = { "entry-${it.id}" }) { entry ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = entry.checked, onCheckedChange = { vm.toggleItem(entry.id) })
                        OutlinedTextField(
                            value = entry.name,
                            onValueChange = { vm.setItemName(entry.id, it) },
                            label = { Text(stringResource(R.string.field_name)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                item(key = "download-selected") {
                    Button(
                        onClick = { gate { vm.downloadPlaylist() } },
                        enabled = selected > 0,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.music_download_selected, selected)) }
                }
            }
            item(key = "list-title") {
                Text(
                    stringResource(R.string.music_list_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (downloads.isEmpty()) {
                item(key = "empty") {
                    Text(stringResource(R.string.music_empty), style = MaterialTheme.typography.bodyMedium)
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
