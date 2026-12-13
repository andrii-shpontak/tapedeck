package app.tapedeck.ui.books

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tapedeck.R
import app.tapedeck.data.BookSummary
import app.tapedeck.data.Repository
import app.tapedeck.ui.common.Badge
import app.tapedeck.ui.common.tapedeckViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class BooksViewModel(private val repository: Repository) : ViewModel() {
    val books: StateFlow<List<BookSummary>?> = repository.observeBooks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun create(name: String, author: String?, onCreated: (Long) -> Unit) {
        viewModelScope.launch { onCreated(repository.createBook(name, author)) }
    }
}

@Composable
fun BooksRoute(onOpenBook: (Long) -> Unit) {
    val vm = tapedeckViewModel(key = "books") { app -> BooksViewModel(app.repository) }
    val books by vm.books.collectAsStateWithLifecycle()
    var showNew by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        val list = books
        if (list != null && list.isEmpty()) {
            Text(
                text = stringResource(R.string.books_empty),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(list.orEmpty(), key = { it.id }) { book ->
                BookCard(book, onClick = { onOpenBook(book.id) })
            }
        }
        ExtendedFloatingActionButton(
            onClick = { showNew = true },
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = { Text(stringResource(R.string.books_new)) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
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
                vm.create(name, author, onOpenBook)
            },
        )
    }
}

@Composable
private fun BookCard(book: BookSummary, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(book.name, style = MaterialTheme.typography.titleMedium)
                book.author?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Text(
                    text = stringResource(R.string.books_parts_done, book.done, book.total),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            BookStateBadge(book)
        }
    }
}

@Composable
private fun BookStateBadge(book: BookSummary) {
    val downloading = book.running + book.queued > 0
    val hasErrors = book.failed > 0
    val label = when {
        downloading -> R.string.book_state_downloading
        hasErrors -> R.string.book_state_errors
        book.total == 0 -> R.string.book_state_empty
        book.done == book.total -> R.string.book_state_done
        else -> R.string.book_state_pending
    }
    Badge(text = stringResource(label), error = !downloading && hasErrors, active = downloading)
}
