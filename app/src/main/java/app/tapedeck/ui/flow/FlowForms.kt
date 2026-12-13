package app.tapedeck.ui.flow

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tapedeck.R
import app.tapedeck.data.AudioFormat
import app.tapedeck.data.BookSummary
import app.tapedeck.data.VideoFormat
import app.tapedeck.engine.SizeEstimate
import app.tapedeck.engine.VideoPresets
import app.tapedeck.ui.common.UrlInputRow
import app.tapedeck.ui.common.sizeLabel

@Composable
private fun NameField(
    value: String,
    onValueChange: (String) -> Unit,
    labelRes: Int,
    modifier: Modifier = Modifier,
    required: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(stringResource(labelRes)) },
        supportingText = if (required && value.isBlank()) {
            { Text(stringResource(R.string.flow_required)) }
        } else {
            null
        },
        singleLine = true,
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun ProbeError(text: String?) {
    if (text == null) return
    Text(
        text = text,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
    )
}

internal fun LazyListScope.probeErrorItem(key: String, error: String?) {
    if (error != null) item(key = key) { ProbeError(error) }
}

@Composable
private fun <T> ModeSwitch(options: List<Pair<T, Int>>, selected: T, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (value, labelRes) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) {
                Text(stringResource(labelRes), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun MoveButtons(first: Boolean, last: Boolean, onMove: (up: Boolean) -> Unit) {
    IconButton(onClick = { onMove(true) }, enabled = !first) {
        Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.action_move_up))
    }
    IconButton(onClick = { onMove(false) }, enabled = !last) {
        Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(R.string.action_move_down))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookSelector(
    state: BookState,
    books: List<BookSummary>,
    selected: BookSummary?,
    onSelect: (Long?) -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    Box {
        OutlinedTextField(
            value = if (state.selectedBookId == null) {
                stringResource(R.string.books_new)
            } else {
                selected?.name.orEmpty()
            },
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.flow_book_label)) },
            trailingIcon = { Icon(Icons.Filled.ExpandMore, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Box(Modifier.matchParentSize().clickable { picking = true })
    }
    if (picking) {
        ModalBottomSheet(onDismissRequest = { picking = false }) {
            Text(
                stringResource(R.string.flow_book_label),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            LazyColumn {
                item(key = "new") {
                    BookOption(
                        title = stringResource(R.string.books_new),
                        subtitle = null,
                        selected = state.selectedBookId == null,
                        onClick = {
                            picking = false
                            onSelect(null)
                        },
                    )
                }
                items(books, key = { it.id }) { book ->
                    val parts = pluralStringResource(R.plurals.parts_count, book.total, book.total)
                    BookOption(
                        title = book.name,
                        subtitle = listOfNotNull(book.author, parts).joinToString(" · "),
                        selected = state.selectedBookId == book.id,
                        onClick = {
                            picking = false
                            onSelect(book.id)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun BookOption(title: String, subtitle: String?, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = subtitle?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        leadingContent = {
            Icon(if (subtitle == null) Icons.Filled.Add else Icons.Filled.Book, contentDescription = null)
        },
        trailingContent = if (selected) {
            { Icon(Icons.Filled.Check, contentDescription = null) }
        } else {
            null
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

internal fun LazyListScope.bookForm(state: BookState, books: List<BookSummary>, vm: NewDownloadViewModel) {
    val selected = books.firstOrNull { it.id == state.selectedBookId }
    val base = selected?.total ?: 0
    item(key = "book-select") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BookSelector(state, books, selected, vm::selectBook)
            if (state.selectedBookId == null) {
                NameField(state.newName, vm::setNewName, R.string.field_name, required = true)
                NameField(state.newAuthor, vm::setNewAuthor, R.string.field_author_optional)
            } else if (selected != null) {
                Text(
                    text = if (selected.total > 0) {
                        pluralStringResource(R.plurals.flow_book_append, selected.total, selected.total)
                    } else {
                        stringResource(R.string.flow_book_empty)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    item(key = "book-mode") {
        ModeSwitch(
            options = listOf(
                BookMode.SINGLE to R.string.flow_mode_one_part,
                BookMode.MULTI to R.string.flow_mode_multi,
                BookMode.PLAYLIST to R.string.flow_mode_playlist,
            ),
            selected = state.mode,
            onSelect = vm::setBookMode,
        )
    }
    when (state.mode) {
        BookMode.SINGLE -> {
            val single = state.single
            item(key = "book-single-url") {
                UrlInputRow(
                    url = single.url,
                    onUrlChange = { vm.setSingleUrl(FlowType.BOOK, it) },
                    actionLabel = stringResource(R.string.action_find),
                    busy = single.probing,
                    onAction = { vm.probeSingle(FlowType.BOOK) },
                )
            }
            probingItem("book-single-probing", single.probing)
            probeErrorItem("book-single-error", single.error)
            if (single.found) {
                item(key = "book-single-name") {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            NameField(single.name, { vm.setSingleName(FlowType.BOOK, it) }, R.string.flow_part_name)
                        }
                    }
                }
            }
        }
        BookMode.MULTI -> {
            var number = base
            for ((index, row) in state.rows.withIndex()) {
                if (row.found) {
                    number++
                    val partNumber = number
                    item(key = "row-${row.id}") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.part_number, partNumber),
                                style = MaterialTheme.typography.titleSmall,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(32.dp).padding(end = 4.dp),
                            )
                            NameField(row.name, { vm.setRowName(row.id, it) }, R.string.flow_part_name, Modifier.weight(1f))
                            MoveButtons(index == 0, index == state.rows.lastIndex) { up -> vm.moveRow(row.id, up) }
                            IconButton(onClick = { vm.removeRow(row.id) }) {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_delete))
                            }
                        }
                    }
                } else {
                    item(key = "row-${row.id}") {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                UrlInputRow(
                                    url = row.url,
                                    onUrlChange = { vm.setRowUrl(row.id, it) },
                                    actionLabel = stringResource(R.string.action_find),
                                    busy = row.probing,
                                    onAction = { vm.probeRow(row.id) },
                                    modifier = Modifier.weight(1f),
                                )
                                if (state.rows.size > 1) {
                                    IconButton(onClick = { vm.removeRow(row.id) }) {
                                        Icon(
                                            Icons.Filled.Close,
                                            contentDescription = stringResource(R.string.action_delete),
                                        )
                                    }
                                }
                            }
                            if (row.probing) ProbingIndicator()
                            ProbeError(row.error)
                        }
                    }
                }
            }
            item(key = "row-add") {
                TextButton(onClick = vm::addRow) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text(stringResource(R.string.flow_add_link), modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
        BookMode.PLAYLIST -> playlistSection(FlowType.BOOK, state.playlist, vm, numberFrom = base + 1)
    }
    item(key = "book-format") { AudioFormatCard(state.format, vm::setBookFormat) }
}

private fun LazyListScope.playlistSection(
    type: FlowType,
    playlist: PlaylistState,
    vm: NewDownloadViewModel,
    numberFrom: Int? = null,
) {
    item(key = "pl-url") {
        UrlInputRow(
            url = playlist.url,
            onUrlChange = { vm.setPlaylistUrl(type, it) },
            actionLabel = stringResource(R.string.action_find),
            busy = playlist.probing,
            onAction = { vm.probePlaylist(type) },
        )
    }
    probingItem("pl-probing", playlist.probing)
    val entries = playlist.items ?: return
    if (type == FlowType.BOOK) {
        item(key = "pl-title") {
            Text(
                stringResource(R.string.playlist_title_format, playlist.title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        item(key = "pl-all") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = playlist.selectedCount == entries.size,
                    onCheckedChange = { vm.setAllItems(type, it) },
                )
                Text(
                    stringResource(R.string.playlist_select_all),
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                )
                Text(
                    stringResource(R.string.flow_selected_k_of_n, playlist.selectedCount, entries.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        item(key = "pl-folder") {
            NameField(playlist.title, { vm.setPlaylistTitle(type, it) }, R.string.field_folder_optional)
        }
    }
    itemsIndexed(entries, key = { _, entry -> "pl-${entry.id}" }) { index, entry ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = entry.checked, onCheckedChange = { vm.toggleItem(type, entry.id) })
            NameField(
                value = entry.name,
                onValueChange = { vm.setItemName(type, entry.id, it) },
                labelRes = if (numberFrom != null) R.string.flow_part_name else R.string.field_name,
                modifier = Modifier.weight(1f),
            )
            if (numberFrom != null) {
                MoveButtons(index == 0, index == entries.lastIndex) { up -> vm.moveItem(type, entry.id, up) }
            }
        }
    }
}

internal fun LazyListScope.musicForm(state: MusicState, vm: NewDownloadViewModel) {
    item(key = "music-mode") {
        ModeSwitch(
            options = listOf(
                MusicMode.SINGLE to R.string.flow_mode_one_song,
                MusicMode.PLAYLIST to R.string.flow_mode_playlist,
            ),
            selected = state.mode,
            onSelect = vm::setMusicMode,
        )
    }
    when (state.mode) {
        MusicMode.SINGLE -> {
            val single = state.single
            item(key = "music-single-url") {
                UrlInputRow(
                    url = single.url,
                    onUrlChange = { vm.setSingleUrl(FlowType.MUSIC, it) },
                    actionLabel = stringResource(R.string.action_find),
                    busy = single.probing,
                    onAction = { vm.probeSingle(FlowType.MUSIC) },
                )
            }
            probingItem("music-single-probing", single.probing)
            probeErrorItem("music-single-error", single.error)
            if (single.found) {
                item(key = "music-single-card") {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            NameField(single.name, { vm.setSingleName(FlowType.MUSIC, it) }, R.string.field_name)
                            NameField(state.artist, vm::setMusicArtist, R.string.field_artist_optional)
                        }
                    }
                }
            }
        }
        MusicMode.PLAYLIST -> playlistSection(FlowType.MUSIC, state.playlist, vm)
    }
    item(key = "music-format") { AudioFormatCard(state.format, vm::setMusicFormat) }
}

@Composable
private fun Mp3Warning() {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Icon(
            Icons.Filled.Schedule,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.audio_format_mp3_warning),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AudioFormatCard(selected: AudioFormat, onSelect: (AudioFormat) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.audio_format_label), style = MaterialTheme.typography.labelLarge)
            Text(
                stringResource(R.string.audio_format_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ModeSwitch(
                options = listOf(
                    AudioFormat.M4A to R.string.audio_format_m4a,
                    AudioFormat.MP3 to R.string.audio_format_mp3,
                ),
                selected = selected,
                onSelect = onSelect,
            )
            if (selected == AudioFormat.MP3) Mp3Warning()
        }
    }
}

private fun videoFormatLabel(format: VideoFormat): Int = when (format) {
    VideoFormat.MP4 -> R.string.video_format_mp4
    VideoFormat.WEBM -> R.string.video_format_webm
    VideoFormat.MP3 -> R.string.video_format_mp3
    VideoFormat.M4A -> R.string.video_format_m4a
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormatAndQuality(state: VideoState, qualities: List<String>, vm: NewDownloadViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.video_format_label), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (format in VideoFormat.entries) {
                FilterChip(
                    selected = format == state.format,
                    onClick = { vm.setFormat(format) },
                    label = { Text(stringResource(videoFormatLabel(format))) },
                )
            }
        }
        if (state.format == VideoFormat.MP3) Mp3Warning()
    }
    if (!state.format.audioOnly) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.video_quality_label), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (key in qualities) {
                    val height = key.toIntOrNull()
                    FilterChip(
                        selected = key == state.quality,
                        onClick = { vm.setQuality(key) },
                        label = {
                            Text(
                                if (height == null) {
                                    stringResource(R.string.video_quality_best)
                                } else {
                                    stringResource(R.string.video_quality_height, height)
                                },
                            )
                        },
                    )
                }
            }
        }
    }
}

internal fun LazyListScope.videoForm(state: VideoState, vm: NewDownloadViewModel) {
    item(key = "video-url") {
        UrlInputRow(
            url = state.url,
            onUrlChange = vm::setVideoUrl,
            actionLabel = stringResource(R.string.action_find),
            busy = state.probing,
            onAction = vm::probeVideo,
        )
    }
    probingItem("video-probing", state.probing)
    probeErrorItem("video-error", state.error)
    val single = state.single
    if (single != null) {
        item(key = "video-single") {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    NameField(single.name, vm::setVideoName, R.string.field_name)
                    FormatAndQuality(state, single.qualities, vm)
                    val bytes = SizeEstimate.bytes(single.formats, single.durationSeconds, state.format, state.quality)
                    if (bytes != null) {
                        Text(
                            stringResource(R.string.video_estimate, sizeLabel(bytes)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    val playlist = state.playlist
    if (playlist != null) {
        item(key = "video-playlist") {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        stringResource(R.string.video_playlist_found, playlist.size),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    FormatAndQuality(state, VideoPresets.availableKeys(null), vm)
                    Text(
                        stringResource(R.string.video_playlist_apply),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
