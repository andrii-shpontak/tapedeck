package app.tapedeck.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tapedeck.R
import app.tapedeck.TapedeckApp
import app.tapedeck.engine.UpdateResult
import app.tapedeck.storage.StorageRoot
import app.tapedeck.ui.common.EngineFailureBanner
import app.tapedeck.ui.common.MessageHost
import app.tapedeck.ui.common.engineFailure
import app.tapedeck.ui.common.tapedeckViewModel
import app.tapedeck.ui.theme.ThemePreference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUi(
    val version: String? = null,
    val updating: Boolean = false,
    val updateResult: String? = null,
)

class SettingsViewModel(private val app: TapedeckApp) : ViewModel() {
    val root: StateFlow<StorageRoot?> = app.storage.root
    val warnMobileData: StateFlow<Boolean> = app.warnMobileData
    val themePreference: StateFlow<ThemePreference> = app.themePreference

    private val uiState = MutableStateFlow(SettingsUi())
    val ui: StateFlow<SettingsUi> = uiState.asStateFlow()

    val downloading: StateFlow<Boolean> = app.database.downloadDao().observeRunningCount()
        .map { it > 0 }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    init {
        viewModelScope.launch {
            val version = readVersion()
            uiState.value = uiState.value.copy(version = version)
        }
    }

    private suspend fun readVersion(): String? = try {
        app.ytDlp.version()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    fun setRoot(uri: Uri) {
        viewModelScope.launch {
            try {
                app.storage.setRoot(uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messageChannel.trySend(app.getString(R.string.storage_lost))
            }
        }
    }

    fun setWarnMobileData(enabled: Boolean) = app.setWarnMobileData(enabled)

    fun setThemePreference(preference: ThemePreference) = app.setThemePreference(preference)

    fun update() {
        if (uiState.value.updating) return
        uiState.value = uiState.value.copy(updating = true, updateResult = null)
        viewModelScope.launch {
            val message = when (val result = app.ytDlp.update()) {
                is UpdateResult.Updated ->
                    app.getString(R.string.settings_updated, result.version ?: readVersion().orEmpty())
                UpdateResult.UpToDate -> app.getString(R.string.settings_up_to_date)
                is UpdateResult.Failed -> app.getString(R.string.settings_update_failed, result.message)
            }
            val version = readVersion()
            uiState.value = uiState.value.copy(updating = false, updateResult = message, version = version)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsRoute(snackbar: SnackbarHostState) {
    val vm = tapedeckViewModel(key = "settings") { app -> SettingsViewModel(app) }
    val root by vm.root.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val downloading by vm.downloading.collectAsStateWithLifecycle()
    val warnMobileData by vm.warnMobileData.collectAsStateWithLifecycle()
    val themePreference by vm.themePreference.collectAsStateWithLifecycle()
    val engineError = engineFailure()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setRoot(uri)
    }
    val uriHandler = LocalUriHandler.current
    val sourceUrl = stringResource(R.string.source_url)

    MessageHost(vm.messages, snackbar)

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.settings_title)) })
        Column(
            modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            engineError?.let { EngineFailureBanner(it) }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp)) {
                    Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleSmall)
                    for (option in ThemePreference.entries) {
                        Row(
                            modifier = Modifier.fillMaxWidth().selectable(
                                selected = option == themePreference,
                                role = Role.RadioButton,
                                onClick = { vm.setThemePreference(option) },
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = option == themePreference, onClick = null)
                            Text(
                                text = stringResource(themeLabel(option)),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
                            )
                        }
                    }
                }
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_folder), style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = root?.name ?: stringResource(R.string.settings_folder_none),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Button(onClick = { picker.launch(null) }) {
                        Text(
                            stringResource(
                                if (root == null) R.string.settings_folder_choose else R.string.settings_folder_change,
                            ),
                        )
                    }
                }
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.settings_mobile_warning),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(R.string.settings_mobile_warning_hint),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Switch(checked = warnMobileData, onCheckedChange = vm::setWarnMobileData)
                }
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.settings_ytdlp), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(
                            R.string.settings_ytdlp_version,
                            ui.version ?: stringResource(R.string.settings_version_unknown),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = vm::update, enabled = !ui.updating && !downloading) {
                        Text(
                            stringResource(if (ui.updating) R.string.settings_updating else R.string.settings_update),
                        )
                    }
                    if (downloading) {
                        Text(stringResource(R.string.settings_update_blocked), style = MaterialTheme.typography.bodySmall)
                    }
                    if (ui.updating) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    ui.updateResult?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            Text(stringResource(R.string.settings_hint), style = MaterialTheme.typography.bodySmall)
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.settings_about), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.settings_license), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { uriHandler.openUri(sourceUrl) }) {
                        Text(stringResource(R.string.settings_source))
                    }
                }
            }
        }
    }
}

private fun themeLabel(option: ThemePreference): Int = when (option) {
    ThemePreference.SYSTEM -> R.string.theme_system
    ThemePreference.LIGHT -> R.string.theme_light
    ThemePreference.DARK -> R.string.theme_dark
}
