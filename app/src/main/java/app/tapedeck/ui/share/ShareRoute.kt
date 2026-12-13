package app.tapedeck.ui.share

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tapedeck.R
import app.tapedeck.data.BookSummary
import app.tapedeck.data.Repository
import app.tapedeck.ui.books.BookDialog
import app.tapedeck.ui.common.tapedeckViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ShareViewModel(private val repository: Repository) : ViewModel() {
    val books: StateFlow<List<BookSummary>> = repository.observeBooks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun createBook(name: String, author: String?, onCreated: (Long) -> Unit) {
        viewModelScope.launch { onCreated(repository.createBook(name, author)) }
    }
}

@Composable
fun ShareRoute(
    url: String,
    onClose: () -> Unit,
    onOpenBook: (bookId: Long, url: String) -> Unit,
    onOpenMusic: (url: String) -> Unit,
    onOpenVideo: (url: String) -> Unit,
) {
    if (url.isBlank()) {
        Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.share_no_url), style = MaterialTheme.typography.bodyLarge)
            Button(onClick = onClose) { Text(stringResource(R.string.action_close)) }
        }
        return
    }

    val vm = tapedeckViewModel(key = "share") { app -> ShareViewModel(app.repository) }
    val books by vm.books.collectAsStateWithLifecycle()
    var showNew by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(stringResource(R.string.share_title), style = MaterialTheme.typography.titleLarge)
        }
        item {
            Text(
                text = url,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        item {
            Text(
                stringResource(R.string.share_add_to_book),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        item {
            TextButton(onClick = { showNew = true }) { Text(stringResource(R.string.share_new_book)) }
        }
        items(books, key = { it.id }) { book ->
            Text(
                text = book.name,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenBook(book.id, url) }
                    .padding(vertical = 12.dp, horizontal = 8.dp),
            )
        }
        item { HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp)) }
        item {
            Button(onClick = { onOpenMusic(url) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.share_music))
            }
        }
        item {
            Button(onClick = { onOpenVideo(url) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.share_video))
            }
        }
        item {
            OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    }

    if (showNew) {
        BookDialog(
            title = stringResource(R.string.new_book_title),
            confirmLabel = stringResource(R.string.action_create),
            initialName = "",
            initialAuthor = "",
            onDismiss = { showNew = false },
            onConfirm = { name, author ->
                showNew = false
                vm.createBook(name, author) { id -> onOpenBook(id, url) }
            },
        )
    }
}
