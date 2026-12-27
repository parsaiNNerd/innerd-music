package io.github.parsainnerd.musicplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.parsainnerd.musicplayer.ArtworkLoader
import io.github.parsainnerd.musicplayer.LibraryTab
import io.github.parsainnerd.musicplayer.LibraryViewModel
import io.github.parsainnerd.musicplayer.OpenGroup
import io.github.parsainnerd.musicplayer.R
import io.github.parsainnerd.musicplayer.visibleTabs
import io.github.parsainnerd.musicplayer.core.Song
import io.github.parsainnerd.musicplayer.core.SortOrder
import java.util.Locale

@Composable
fun TracksScreen(viewModel: LibraryViewModel) {
    var searching by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var details by remember { mutableStateOf<Song?>(null) }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    // A file from another app opens the player over whatever is shown.
    LaunchedEffect(viewModel.openPlayer) {
        if (viewModel.openPlayer) {
            showSettings = false
            showQueue = false
            showPlayer = true
            viewModel.openPlayer = false
        }
    }
    // Changes only when a song is first loaded or the queue is cleared.
    val hasSong by remember { derivedStateOf { viewModel.player.nowPlaying != null } }
    val closeSearch = {
        searching = false
        viewModel.search("")
    }
    BackHandler(enabled = searching, onBack = closeSearch)
    // Registered after the search handler, so Back leaves the artist or folder first.
    val group = viewModel.openGroup
    BackHandler(enabled = group != null, onBack = viewModel::closeGroup)

    // Hidden from screen readers while the now-playing screen covers it.
    val covered = if (showSettings || (showPlayer && hasSong)) Modifier.clearAndSetSemantics {} else Modifier
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize().then(covered)) {
        Column(
            Modifier.windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            ),
        ) {
            if (group != null) {
                val playlistCover: (@Composable () -> Unit)? = if (group is OpenGroup.Playlist) {
                    { PlaylistCover(viewModel, collageSongs(viewModel.groupSongs.orEmpty()), 52.dp) }
                } else {
                    null
                }
                GroupBar(group, viewModel::closeGroup, playlistCover)
            } else {
                if (searching) {
                    SearchBar(viewModel.query, viewModel.tab, viewModel::search, closeSearch)
                } else {
                    // Sorting applies to the Tracks list only.
                    val sort = viewModel.sort.takeIf { viewModel.tab == LibraryTab.TRACKS }
                    TitleBar(sort, viewModel::sortBy, { searching = true }) {
                        focusManager.clearFocus()
                        showSettings = true
                    }
                }
                TabRow(visibleTabs(viewModel.hiddenTabs), viewModel.tab) { selected ->
                    searching = false
                    focusManager.clearFocus()
                    viewModel.selectTab(selected)
                }
            }
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
                modifier = Modifier.fillMaxWidth().weight(1f),
            ) {
                // Includes the keyboard, so the last results can scroll above it.
                // With the mini-player shown, it takes this space instead.
                val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues()
                val bottom = if (hasSong) PaddingValues() else insets
                val onDetails: (Song) -> Unit = { details = it }
                val open: (OpenGroup) -> Unit = {
                    focusManager.clearFocus()
                    viewModel.open(it)
                }
                when {
                    group != null -> GroupSongList(viewModel, bottom, onDetails)
                    viewModel.tab == LibraryTab.TRACKS -> SongList(viewModel, searching, bottom, onDetails)
                    viewModel.tab == LibraryTab.ARTISTS -> ArtistList(viewModel, bottom, open)
                    viewModel.tab == LibraryTab.FOLDERS -> FolderList(viewModel, bottom, open)
                    viewModel.tab == LibraryTab.ALBUMS -> AlbumList(viewModel, bottom, open)
                    else -> PlaylistList(viewModel, bottom, open)
                }
            }
            // Below the list, not over it, so the last rows stay reachable.
            if (hasSong) {
                MiniPlayer(
                    viewModel,
                    onOpen = {
                        focusManager.clearFocus()
                        showPlayer = true
                    },
                    onQueue = { showQueue = true },
                    modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
                )
            }
        }
    }

    // Composed after the search handler, so Back closes this screen first.
    AnimatedVisibility(
        visible = showPlayer && hasSong,
        enter = slideInVertically { it },
        exit = slideOutVertically { it },
    ) {
        NowPlayingScreen(viewModel, onClose = { showPlayer = false })
    }

    if (showSettings) {
        SettingsScreen(viewModel, onClose = { showSettings = false })
    }

    if (showQueue && hasSong) {
        QueueSheet(viewModel.player, onDismiss = { showQueue = false })
    }
    PlaylistDialogs(viewModel)
    details?.let { song -> DetailsDialog(song) { details = null } }
}

@Composable
private fun TitleBar(sort: SortOrder?, onSort: (SortOrder) -> Unit, onSearch: () -> Unit, onSettings: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 20.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.title),
            fontSize = 36.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onSearch) {
            Icon(painterResource(R.drawable.ic_search), stringResource(R.string.search))
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(painterResource(R.drawable.ic_more), stringResource(R.string.more_options))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (sort != null) {
                    Text(
                        stringResource(R.string.sort_by),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                if (sort != null) SortOrder.entries.forEach { order ->
                    DropdownMenuItem(
                        text = { Text(stringResource(sortLabel(order))) },
                        trailingIcon = if (order == sort) {
                            { Icon(painterResource(R.drawable.ic_check), null) }
                        } else {
                            null
                        },
                        onClick = {
                            menu = false
                            onSort(order)
                        },
                    )
                }
                if (sort != null) HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.settings)) },
                    onClick = {
                        menu = false
                        onSettings()
                    },
                )
            }
        }
    }
}

internal fun sortLabel(order: SortOrder): Int = when (order) {
    SortOrder.TITLE -> R.string.sort_title
    SortOrder.ARTIST -> R.string.sort_artist
    SortOrder.DATE_ADDED -> R.string.sort_date
    SortOrder.DURATION -> R.string.sort_duration
}

@Composable
private fun SearchBar(query: String, tab: LibraryTab, onQuery: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    // Not when coming back to earlier results from an artist or folder.
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    val color = MaterialTheme.colorScheme.onBackground
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 20.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.close_search))
        }
        Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            if (query.isEmpty()) {
                val hint = when (tab) {
                    LibraryTab.TRACKS -> R.string.search_hint
                    LibraryTab.ARTISTS -> R.string.search_hint_artists
                    LibraryTab.FOLDERS -> R.string.search_hint_folders
                    LibraryTab.PLAYLISTS -> R.string.search_hint_playlists
                    LibraryTab.ALBUMS -> R.string.search_hint_albums
                }
                Text(stringResource(hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = TextStyle(color = color, fontSize = 16.sp),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        if (query.isNotEmpty()) {
            IconButton(onClick = { onQuery("") }) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_search))
            }
        }
    }
}

@Composable
private fun SongList(
    viewModel: LibraryViewModel,
    searching: Boolean,
    bottom: PaddingValues,
    onDetails: (Song) -> Unit,
) {
    val songs = viewModel.songs
    when {
        viewModel.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        songs.isEmpty() -> Box(Modifier.fillMaxSize().padding(bottom), Alignment.Center) {
            Text(
                stringResource(if (viewModel.query.isBlank()) R.string.no_songs else R.string.no_results),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        else -> Box(Modifier.fillMaxSize()) {
            val indexed = viewModel.sort == SortOrder.TITLE && !searching
            LazyColumn(
                state = viewModel.listState,
                contentPadding = bottom,
                modifier = Modifier.fillMaxSize().padding(end = if (indexed) INDEX_WIDTH else 0.dp),
            ) {
                items(songs, key = { it.id }, contentType = { "song" }) { song ->
                    SongRow(song, viewModel, viewModel::play, onDetails)
                }
            }
            if (indexed) {
                AlphabetIndex(
                    songs,
                    onJump = { viewModel.listState.requestScrollToItem(it) },
                    modifier = Modifier.align(Alignment.CenterEnd).padding(bottom).padding(vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
internal fun SongRow(
    song: Song,
    viewModel: LibraryViewModel,
    onPlay: (Song) -> Unit,
    onDetails: (Song) -> Unit,
    /** The playlist this row is shown in, which it can then be removed from. */
    removeFrom: Long? = null,
    /** The drag handle of a reorderable list. */
    handle: (@Composable () -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        Row(
            Modifier.fillMaxWidth().clickable { onPlay(song) }.height(76.dp).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(song, viewModel.artwork, 52.dp, RoundedCornerShape(14.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    song.artist.ifBlank { stringResource(R.string.unknown_artist) },
                    color = muted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                formatDuration(song.durationMs),
                color = muted,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 8.dp),
            )
            handle?.invoke()
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(painterResource(R.drawable.ic_more), stringResource(R.string.more_options), tint = muted)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    // Read only while the menu is open, so hearts never redraw the list.
                    val favorite = song.id in viewModel.favoriteIds
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.play_next)) },
                        onClick = {
                            menu = false
                            viewModel.playNext(song)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.add_to_queue)) },
                        onClick = {
                            menu = false
                            viewModel.addToQueue(song)
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(stringResource(if (favorite) R.string.remove_favorite else R.string.add_favorite))
                        },
                        onClick = {
                            menu = false
                            viewModel.setFavorite(song, !favorite)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.add_to_playlist)) },
                        onClick = {
                            menu = false
                            viewModel.pickPlaylist(song)
                        },
                    )
                    if (removeFrom != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.remove_from_playlist)) },
                            onClick = {
                                menu = false
                                viewModel.removeFromPlaylist(removeFrom, song)
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.details)) },
                        onClick = {
                            menu = false
                            onDetails(song)
                        },
                    )
                }
            }
        }
        HorizontalDivider(Modifier.padding(start = 84.dp, end = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
internal fun Cover(song: Song?, artwork: ArtworkLoader, size: Dp, shape: Shape) {
    val bitmap by produceState(song?.let(artwork::cached)?.asImageBitmap(), song) {
        value = song?.let { artwork.cached(it) ?: artwork.load(it) }?.asImageBitmap()
    }
    Box(
        Modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
        Alignment.Center,
    ) {
        val image = bitmap
        if (image == null) {
            Icon(painterResource(R.drawable.ic_note), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

internal fun formatDuration(milliseconds: Long): String {
    val total = milliseconds / 1000
    val hours = total / 3600
    val minutes = total / 60 % 60
    val seconds = total % 60
    return if (hours > 0) {
        String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.getDefault(), "%d:%02d", minutes, seconds)
    }
}
