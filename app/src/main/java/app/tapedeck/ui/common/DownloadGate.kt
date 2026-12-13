package app.tapedeck.ui.common

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import app.tapedeck.R
import app.tapedeck.TapedeckApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val PREFS = TapedeckApp.UI_PREFS
private const val KEY_NOTIFICATIONS_ASKED = "notifications_asked"

private fun Context.needsNotificationPrompt(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
    val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    if (granted) return false
    return !getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_NOTIFICATIONS_ASKED, false)
}

private fun Context.onCellularOnly(): Boolean {
    val manager = getSystemService(ConnectivityManager::class.java) ?: return false
    val network = manager.activeNetwork ?: return false
    val caps = manager.getNetworkCapabilities(network) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
        !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
        !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
}

class DownloadGateHolder : ViewModel() {
    var pending: (() -> Unit)? = null
}

@Composable
fun rememberDownloadGate(snackbar: SnackbarHostState): (() -> Unit) -> Unit {
    val context = LocalContext.current
    val app = context.tapedeckApp
    val storage = app.storage
    val scope = rememberCoroutineScope()
    val holder = viewModel<DownloadGateHolder>()

    val showMessage: (Int) -> Unit = { messageRes ->
        scope.launch { snackbar.showSnackbar(context.getString(messageRes)) }
    }

    val finish: (Int) -> Unit = { lostMessageRes ->
        val action = holder.pending
        holder.pending = null
        if (action != null) action() else showMessage(lostMessageRes)
    }

    var showMobileDialog by rememberSaveable { mutableStateOf(false) }
    var dontShowAgain by rememberSaveable { mutableStateOf(false) }

    val checkNetwork: () -> Unit = {
        if (app.warnMobileData.value && context.onCellularOnly()) {
            dontShowAgain = false
            showMobileDialog = true
        } else {
            finish(R.string.download_press_again)
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { checkNetwork() }

    val proceed: () -> Unit = {
        if (context.needsNotificationPrompt()) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_NOTIFICATIONS_ASKED, true)
                .apply()
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            checkNetwork()
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri == null) {
            holder.pending = null
            showMessage(R.string.storage_pick_needed)
        } else {
            scope.launch {
                val saved = try {
                    storage.setRoot(uri)
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                if (saved) {
                    if (holder.pending == null) showMessage(R.string.storage_picked_retry) else proceed()
                } else {
                    holder.pending = null
                    showMessage(R.string.storage_lost)
                }
            }
        }
    }

    if (showMobileDialog) {
        AlertDialog(
            onDismissRequest = {
                showMobileDialog = false
                holder.pending = null
            },
            title = { Text(stringResource(R.string.mobile_data_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.mobile_data_text))
                    Row(
                        modifier = Modifier.fillMaxWidth().toggleable(
                            value = dontShowAgain,
                            role = Role.Checkbox,
                            onValueChange = { dontShowAgain = it },
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = dontShowAgain, onCheckedChange = null)
                        Text(
                            text = stringResource(R.string.mobile_data_dont_show),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showMobileDialog = false
                    if (dontShowAgain) app.setWarnMobileData(false)
                    finish(R.string.download_press_again)
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showMobileDialog = false
                    holder.pending = null
                }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    return { action ->
        holder.pending = action
        if (storage.root.value == null) folderLauncher.launch(null) else proceed()
    }
}
