package app.tapedeck.ui.common

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.tapedeck.TapedeckApp

val Context.tapedeckApp: TapedeckApp
    get() = applicationContext as TapedeckApp

@Composable
inline fun <reified VM : ViewModel> tapedeckViewModel(
    key: String? = null,
    crossinline create: (TapedeckApp) -> VM,
): VM {
    val app = LocalContext.current.tapedeckApp
    return viewModel<VM>(
        key = key,
        factory = viewModelFactory { initializer { create(app) } },
    )
}
