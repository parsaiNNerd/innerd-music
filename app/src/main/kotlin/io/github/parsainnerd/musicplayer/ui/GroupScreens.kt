package io.github.parsainnerd.musicplayer.ui

import io.github.parsainnerd.musicplayer.RECENT_ID
import io.github.parsainnerd.musicplayer.MOST_ID
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.parsainnerd.musicplayer.FAVORITES_ID
import io.github.parsainnerd.musicplayer.LibraryTab
import io.github.parsainnerd.musicplayer.LibraryViewModel
import io.github.parsainnerd.musicplayer.OpenGroup
import io.github.parsainnerd.musicplayer.R
import io.github.parsainnerd.musicplayer.core.Song

/** Scrolls sideways when the labels do not fit; the selected tab is kept in view. */
@Composable
internal fun TabRow(tabs: List<LibraryTab>, selected: LibraryTab, onSelect: (LibraryTab) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
        // With room to spare, the tabs share the width evenly.
        val slot = maxWidth / tabs.size
        Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup()) {
            tabs.forEach { tab ->
                val active = tab == selected
                val label = when (tab) {
                    LibraryTab.TRACKS -> R.string.tracks
                    LibraryTab.ARTISTS -> R.string.artists
                    LibraryTab.FOLDERS -> R.string.folders
                    LibraryTab.PLAYLISTS -> R.string.playlists
                    LibraryTab.ALBUMS -> R.string.albums
                }
                // Remembered per tab, as hiding one moves the others.
                val view = remember(tab) { BringIntoViewRequester() }
                LaunchedEffect(active, slot) {
                    if (active) {
                        // Positions are known only after the first layout.
                        withFrameNanos {}
                        view.bringIntoView()
                    }
                }
                Column(
                    Modifier
                        .bringIntoViewRequester(view)
                        .widthIn(min = slot)
                        .clip(RoundedCornerShape(12.dp))
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(tab) })
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(label),
                        fontSize = 15.sp,
                        maxLines = 1,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) {
                            MaterialTheme.colorScheme.onBackground
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .width(32.dp)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(if (active) MaterialTheme.colorScheme.primary else Color.Transparent),
                    )
                }
            }
        }
    }
}

/** Title and back button of an open group; an album also shows its artist. */
@Composable
internal fun GroupBar(
    group: OpenGroup,
    onBack: () -> Unit,
    /** A cover shown before the title. */
    cover: (@Composable () -> Unit)? = null,
) {
    val title = when (group) {
        is OpenGroup.Artist -> group.name.ifEmpty { stringResource(R.string.unknown_artist) }
        is OpenGroup.Folder -> if (group.path.isEmpty()) stringResource(R.string.internal_storage) else group.name
        is OpenGroup.Playlist -> when (group.id) {
            RECENT_ID -> stringResource(R.string.recently_played)
            MOST_ID -> stringResource(R.string.most_played)
            else -> group.name.ifEmpty { stringResource(R.string.favorites) }
        }
        is OpenGroup.Album -> group.name.ifEmpty { stringResource(R.string.unknown_artist) }
    }
    // The Unknown album holds many artists, so it names none.
    val subtitle = (group as? OpenGroup.Album)?.takeIf { it.name.isNotEmpty() }
        ?.let { it.artist.ifEmpty { stringResource(R.string.unknown_artist) } }
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 20.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
        }
        if (cover != null) cover()
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(
                title,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun GroupSongList(viewModel: LibraryViewModel, bottom: PaddingValues, onDetails: (Song) -> Unit) {
    val songs = viewModel.groupSongs
    if (songs == null) {
        Loading()
        return
    }
    val playlist = viewModel.openGroup as? OpenGroup.Playlist
    if (songs.isEmpty()) {
        Empty(R.string.no_songs_here, bottom)
        return
    }
    // Favorites has its own menu entry for removing.
    val removeFrom = playlist?.id?.takeIf { it > FAVORITES_ID }
    // Only the user's own playlists have an order to change.
    if (playlist != null && playlist.id > FAVORITES_ID) {
        ReorderList(viewModel, playlist.id, songs, bottom, onDetails)
        return
    }
    LazyColumn(state = viewModel.groupListState, contentPadding = bottom, modifier = Modifier.fillMaxSize()) {
        items(songs, key = { it.id }, contentType = { "song" }) { song ->
            SongRow(song, viewModel, viewModel::playFromGroup, onDetails, removeFrom)
        }
    }
}

@Composable
internal fun ArtistList(viewModel: LibraryViewModel, bottom: PaddingValues, onOpen: (OpenGroup) -> Unit) {
    val artists = viewModel.artists
    when {
        artists == null -> Loading()
        artists.isEmpty() -> Empty(if (viewModel.query.isBlank()) R.string.no_artists else R.string.no_results, bottom)
        else -> LazyColumn(state = viewModel.artistListState, contentPadding = bottom, modifier = Modifier.fillMaxSize()) {
            items(artists, key = { it.key }, contentType = { "artist" }) { artist ->
                GroupRow(
                    name = artist.name.ifEmpty { stringResource(R.string.unknown_artist) },
                    count = artist.songCount.toInt(),
                    path = null,
                    onClick = { onOpen(OpenGroup.Artist(artist.key, artist.name)) },
                ) {
                    Cover(viewModel.songFor(artist.songId), viewModel.artwork, 52.dp, RoundedCornerShape(14.dp))
                }
            }
        }
    }
}

@Composable
internal fun FolderList(viewModel: LibraryViewModel, bottom: PaddingValues, onOpen: (OpenGroup) -> Unit) {
    val folders = viewModel.folders
    when {
        folders == null -> Loading()
        folders.isEmpty() -> Empty(if (viewModel.query.isBlank()) R.string.no_folders else R.string.no_results, bottom)
        else -> LazyColumn(state = viewModel.folderListState, contentPadding = bottom, modifier = Modifier.fillMaxSize()) {
            items(folders, key = { it.path }, contentType = { "folder" }) { folder ->
                val root = stringResource(R.string.internal_storage)
                GroupRow(
                    name = if (folder.path.isEmpty()) root else folder.name,
                    count = folder.songCount.toInt(),
                    path = if (folder.sharesName) folder.path.ifEmpty { root } else null,
                    onClick = { onOpen(OpenGroup.Folder(folder.path, folder.name)) },
                ) {
                    Box(
                        Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_folder),
                            null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AlbumList(viewModel: LibraryViewModel, bottom: PaddingValues, onOpen: (OpenGroup) -> Unit) {
    val albums = viewModel.albums
    when {
        albums == null -> Loading()
        albums.isEmpty() -> Empty(if (viewModel.query.isBlank()) R.string.no_albums else R.string.no_results, bottom)
        else -> LazyColumn(state = viewModel.albumListState, contentPadding = bottom, modifier = Modifier.fillMaxSize()) {
            items(albums, key = { it.key }, contentType = { "album" }) { album ->
                val unknown = stringResource(R.string.unknown_artist)
                GroupRow(
                    name = album.name.ifEmpty { unknown },
                    subtitle = if (album.name.isEmpty()) null else album.artist.ifEmpty { unknown },
                    count = album.songCount.toInt(),
                    path = null,
                    onClick = { onOpen(OpenGroup.Album(album.key, album.name, album.artist)) },
                ) {
                    Cover(viewModel.songFor(album.songId), viewModel.artwork, 52.dp, RoundedCornerShape(14.dp))
                }
            }
        }
    }
}

@Composable
internal fun GroupRow(
    name: String,
    count: Int,
    path: String?,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
    subtitle: String? = null,
    image: @Composable () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .heightIn(min = 76.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            image()
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(name, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(subtitle, color = muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(songCount(count), color = muted, fontSize = 13.sp)
                if (path != null) {
                    Text(path, color = muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            trailing()
        }
        HorizontalDivider(Modifier.padding(start = 84.dp, end = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun songCount(count: Int) =
    if (count == 1) stringResource(R.string.one_song) else stringResource(R.string.song_count, count)

@Composable
internal fun Loading() {
    Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
}

@Composable
internal fun Empty(message: Int, bottom: PaddingValues) {
    Box(Modifier.fillMaxSize().padding(bottom), Alignment.Center) {
        Text(stringResource(message), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
