package io.github.parsainnerd.musicplayer.ui

import io.github.parsainnerd.musicplayer.core.Song
import io.github.parsainnerd.musicplayer.RECENT_ID
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.parsainnerd.musicplayer.FAVORITES_ID
import io.github.parsainnerd.musicplayer.LibraryViewModel
import io.github.parsainnerd.musicplayer.OpenGroup
import io.github.parsainnerd.musicplayer.PlaylistDialog
import io.github.parsainnerd.musicplayer.R
import io.github.parsainnerd.musicplayer.core.Playlist

@Composable
internal fun PlaylistList(viewModel: LibraryViewModel, bottom: PaddingValues, onOpen: (OpenGroup) -> Unit) {
    val playlists = viewModel.playlists
    if (playlists == null) {
        Loading()
        return
    }
    val searching = viewModel.query.isNotBlank()
    if (searching && playlists.isEmpty()) {
        Empty(R.string.no_results, bottom)
        return
    }
    val favorites = playlists.firstOrNull { it.id == FAVORITES_ID }
    val smart = playlists.filter { it.id < FAVORITES_ID }
    val own = playlists.filter { it.id > FAVORITES_ID }
    LazyColumn(state = viewModel.playlistListState, contentPadding = bottom, modifier = Modifier.fillMaxSize()) {
        if (favorites != null) {
            item(key = FAVORITES_ID, contentType = "favorites") {
                GroupRow(
                    name = stringResource(R.string.favorites),
                    count = favorites.songCount.toInt(),
                    path = null,
                    onClick = { onOpen(OpenGroup.Playlist(FAVORITES_ID, "")) },
                ) {
                    Tile(R.drawable.ic_heart, accent = true)
                }
            }
        }
        items(smart, key = { it.id }, contentType = { "smart" }) { list ->
                val recent = list.id == RECENT_ID
                GroupRow(
                    name = stringResource(if (recent) R.string.recently_played else R.string.most_played),
                    count = list.songCount.toInt(),
                    path = null,
                    onClick = { onOpen(OpenGroup.Playlist(list.id, "")) },
                ) {
                    Tile(if (recent) R.drawable.ic_history else R.drawable.ic_chart)
                }
        }
        if (!searching) {
            item(key = "new", contentType = "new") {
                ActionRow(stringResource(R.string.new_playlist)) { viewModel.show(PlaylistDialog.Create(null)) }
            }
        }
        items(own, key = { it.id }, contentType = { "playlist" }) { playlist ->
            PlaylistRow(viewModel, playlist, onOpen)
        }
        if (!searching && own.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) {
                    Text(stringResource(R.string.no_playlists), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun PlaylistRow(viewModel: LibraryViewModel, playlist: Playlist, onOpen: (OpenGroup) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    GroupRow(
        name = playlist.name,
        count = playlist.songCount.toInt(),
        path = null,
        onClick = { onOpen(OpenGroup.Playlist(playlist.id, playlist.name)) },
        trailing = {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(
                        painterResource(R.drawable.ic_more),
                        stringResource(R.string.more_options),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.rename)) },
                        onClick = {
                            menu = false
                            viewModel.show(PlaylistDialog.Rename(playlist.id, playlist.name))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete)) },
                        onClick = {
                            menu = false
                            viewModel.show(PlaylistDialog.Delete(playlist.id, playlist.name))
                        },
                    )
                }
            }
        },
    ) {
        PlaylistCover(viewModel, playlist.coverIds.mapNotNull { viewModel.songFor(it) }, 52.dp)
    }
}

/** The songs a playlist's cover is made of: one per album, at most four. */
internal fun collageSongs(songs: List<Song>): List<Song> {
    val albums = HashSet<String>()
    return songs.asSequence().filter { albums.add(it.albumArtUri) }.take(4).toList()
}

/** One cover, or a 2x2 collage when the playlist spans several albums. */
@Composable
internal fun PlaylistCover(viewModel: LibraryViewModel, songs: List<Song>, size: Dp) {
    if (songs.size < 2) {
        Cover(songs.firstOrNull(), viewModel.artwork, size, RoundedCornerShape(14.dp))
        return
    }
    Column(Modifier.size(size).clip(RoundedCornerShape(14.dp))) {
        for (row in 0..1) {
            Row {
                for (column in 0..1) {
                    Cover(songs[(row * 2 + column) % songs.size], viewModel.artwork, size / 2, RectangleShape)
                }
            }
        }
    }
}

@Composable
private fun Tile(icon: Int, accent: Boolean = false) {
    Box(
        Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            null,
            tint = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ActionRow(label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 68.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tile(R.drawable.ic_add, accent = true)
        Spacer(Modifier.width(16.dp))
        Text(label, fontSize = 17.sp, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun PlaylistDialogs(viewModel: LibraryViewModel) {
    val cancel: @Composable () -> Unit = {
        TextButton(onClick = viewModel::dismissDialog) { Text(stringResource(R.string.cancel)) }
    }
    when (val dialog = viewModel.dialog) {
        null -> Unit
        is PlaylistDialog.Pick -> AlertDialog(
            onDismissRequest = viewModel::dismissDialog,
            confirmButton = cancel,
            title = { Text(stringResource(R.string.add_to_playlist)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(dialog.playlists, key = { it.id }) { playlist ->
                        val name = playlist.name.ifEmpty { stringResource(R.string.favorites) }
                        PickRow(name) { viewModel.addToPlaylist(playlist.id, name, dialog.song) }
                    }
                    item(key = "new") {
                        PickRow(stringResource(R.string.new_playlist)) {
                            viewModel.show(PlaylistDialog.Create(dialog.song))
                        }
                    }
                }
            },
        )
        is PlaylistDialog.Create -> NameDialog(
            title = stringResource(R.string.new_playlist),
            initial = "",
            confirm = stringResource(R.string.create),
            dismiss = cancel,
            onDismiss = viewModel::dismissDialog,
        ) { viewModel.createPlaylist(it, dialog.song) }
        is PlaylistDialog.Rename -> NameDialog(
            title = stringResource(R.string.rename),
            initial = dialog.name,
            confirm = stringResource(R.string.ok),
            dismiss = cancel,
            onDismiss = viewModel::dismissDialog,
        ) { viewModel.renamePlaylist(dialog.id, it) }
        is PlaylistDialog.Delete -> AlertDialog(
            onDismissRequest = viewModel::dismissDialog,
            confirmButton = {
                TextButton(onClick = { viewModel.deletePlaylist(dialog.id) }) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = cancel,
            title = { Text(stringResource(R.string.delete_playlist)) },
            text = { Text(stringResource(R.string.delete_playlist_body, dialog.name)) },
        )
    }
}

@Composable
private fun PickRow(label: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp)) {
        Text(label, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    dismiss: @Composable () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text(confirm) }
        },
        dismissButton = dismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text(stringResource(R.string.playlist_name)) },
                modifier = Modifier.focusRequester(focus),
            )
        },
    )
}
