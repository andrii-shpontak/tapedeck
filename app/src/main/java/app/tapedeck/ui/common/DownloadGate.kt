package app.tapedeck.ui.common

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import app.tapedeck.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val PREFS = "tapedeck_ui"
private const val KEY_NOTIFICATIONS_ASKED = "notifications_asked"

private fun Context.needsNotificationPrompt(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
    val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    if (granted) return false
    return !getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_NOTIFICATIONS_ASKED, false)
}

class DownloadGateHolder : ViewModel() {
    var pending: (() -> Unit)? = null
}

@Composable
fun rememberDownloadGate(snackbar: SnackbarHostState): (() -> Unit) -> Unit {
    val context = LocalContext.current
    val storage = context.tapedeckApp.storage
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

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { finish(R.string.download_press_again) }

    val proceed: () -> Unit = {
        if (context.needsNotificationPrompt()) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_NOTIFICATIONS_ASKED, true)
                .apply()
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            finish(R.string.download_press_again)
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

    return { action ->
        holder.pending = action
        if (storage.root.value == null) folderLauncher.launch(null) else proceed()
    }
}
