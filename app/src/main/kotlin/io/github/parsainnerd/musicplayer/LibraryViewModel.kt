package io.github.parsainnerd.musicplayer

import android.app.Application
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.parsainnerd.musicplayer.core.AddResult
import io.github.parsainnerd.musicplayer.core.AlbumGroup
import io.github.parsainnerd.musicplayer.core.ArtistGroup
import io.github.parsainnerd.musicplayer.core.FolderGroup
import io.github.parsainnerd.musicplayer.core.Playlist
import io.github.parsainnerd.musicplayer.core.Song
import io.github.parsainnerd.musicplayer.core.SongLibrary
import io.github.parsainnerd.musicplayer.core.SortOrder
import io.github.parsainnerd.musicplayer.playback.PlayerConnection
import io.github.parsainnerd.musicplayer.playback.toMediaItem
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("library", Context.MODE_PRIVATE)
    // First used off the main thread, when the songs are indexed.
    private val library by lazy {
        SongLibrary().apply {
            // Stays on this phone: this directory is never part of a cloud backup.
            openStore(File(getApplication<Application>().noBackupFilesDir, "collections.txt").path)
        }
    }
    private val libraryReady = CompletableDeferred<Unit>()
    // Changes to favorites and playlists are saved one at a time, in order.
    private val changes = Mutex()
    private var pendingFavorites = 0
    private var favoritesJob: Job? = null
    private var playlistsJob: Job? = null
    // Observable, so the mini-player finds its cover once the library has loaded.
    private var songsById by mutableStateOf(emptyMap<Long, Song>())
    private var playJob: Job? = null
    private var indexed = false
    private var started = false
    private var loadJob: Job? = null
    private var queryJob: Job? = null
    private var artistsJob: Job? = null
    private var foldersJob: Job? = null
    private var albumsJob: Job? = null
    private var groupJob: Job? = null
    private var changeJob: Job? = null
    private var shownFor: Pair<String, SortOrder>? = null
    private var artistsShownFor = ""
    private var foldersShownFor = ""
    private var playlistsShownFor = ""
    private var albumsShownFor = ""

    val artwork = ArtworkLoader(application)
    val player = PlayerConnection(application)
    val lyrics = LyricsLoader(application)
    val listState = LazyListState()
    val artistListState = LazyListState()
    val folderListState = LazyListState()
    val albumListState = LazyListState()
    var groupListState = LazyListState()
        private set

    var tab by mutableStateOf(
        LibraryTab.entries.firstOrNull { it.name == preferences.getString("tab", null) } ?: LibraryTab.TRACKS,
    )
        private set

    /** Null until the library is indexed. */
    var artists by mutableStateOf<List<ArtistGroup>?>(null)
        private set
    var folders by mutableStateOf<List<FolderGroup>?>(null)
        private set
    var albums by mutableStateOf<List<AlbumGroup>?>(null)
        private set
    val playlistListState = LazyListState()
    var playlists by mutableStateOf<List<Playlist>?>(null)
        private set
    var favoriteIds by mutableStateOf(emptySet<Long>())
        private set
    var dialog by mutableStateOf<PlaylistDialog?>(null)
        private set
    var openGroup by mutableStateOf<OpenGroup?>(null)
        private set

    /** Songs of [openGroup]; null while they are being fetched. */
    var groupSongs by mutableStateOf<List<Song>?>(null)
        private set

    var songs by mutableStateOf<List<Song>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set
    var query by mutableStateOf("")
        private set
    private val settings = Settings(application)
    var theme by mutableStateOf(settings.theme)
        private set
    var defaultSort by mutableStateOf(settings.defaultSort)
        private set

    /** The list's sort. It starts as [defaultSort]; a change from the list lasts until the app closes. */
    var sort by mutableStateOf(defaultSort)
        private set

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            // A media scan sends many notifications; reload once they settle.
            changeJob?.cancel()
            changeJob = viewModelScope.launch {
                delay(1000)
                reload()
            }
        }
    }

    fun start() {
        if (started) return
        started = true
        getApplication<Application>().contentResolver
            .registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        reload()
    }

    /** Searches the list of the current tab only. */
    fun search(text: String) {
        query = text
        when (tab) {
            LibraryTab.TRACKS -> refresh()
            LibraryTab.ARTISTS -> refreshArtists()
            LibraryTab.FOLDERS -> refreshFolders()
            LibraryTab.PLAYLISTS -> refreshPlaylists()
            LibraryTab.ALBUMS -> refreshAlbums()
        }
    }

    /** A search belongs to one tab, so changing tabs ends it. */
    fun selectTab(selected: LibraryTab) {
        if (selected == tab) return
        if (query.isNotEmpty()) search("")
        tab = selected
        preferences.edit().putString("tab", selected.name).apply()
    }

    fun open(group: OpenGroup) {
        openGroup = group
        groupSongs = null
        groupListState = LazyListState()
        refreshGroup()
    }

    fun closeGroup() {
        groupJob?.cancel()
        openGroup = null
        groupSongs = null
    }

    fun sortBy(order: SortOrder) {
        sort = order
        refresh()
    }

    fun chooseTheme(chosen: AppTheme) {
        theme = chosen
        settings.theme = chosen
    }

    /** Also sorts the list that way now. */
    fun chooseDefaultSort(order: SortOrder) {
        defaultSort = order
        settings.defaultSort = order
        sortBy(order)
    }

    /** Plays [song] with the list as shown (search and sort order) as the queue. */
    fun play(song: Song) = play(song, songs)

    /** Plays [song] with the songs of the open group as the queue. */
    fun playFromGroup(song: Song) = play(song, groupSongs.orEmpty())

    private fun play(song: Song, shown: List<Song>) {
        val unknown = getApplication<Application>().getString(R.string.unknown_artist)
        playJob?.cancel()
        playJob = viewModelScope.launch {
            val (items, index) = withContext(Dispatchers.Default) {
                shown.map { it.toMediaItem(unknown) } to shown.indexOfFirst { it.id == song.id }
            }
            if (index >= 0) player.play(items, index)
        }
    }

    fun setFavorite(song: Song, favorite: Boolean) {
        // Every heart changes at once; saving follows.
        favoriteIds = if (favorite) favoriteIds + song.id else favoriteIds - song.id
        if (!favorite && (openGroup as? OpenGroup.Playlist)?.id == FAVORITES_ID) {
            groupSongs = groupSongs?.filterNot { it.id == song.id }
        }
        pendingFavorites++
        change {
            val saved = try {
                withContext(Dispatchers.Default) {
                    if (favorite) {
                        library.addToPlaylist(FAVORITES_ID, song.id) != AddResult.FAILED
                    } else {
                        library.removeFromPlaylist(FAVORITES_ID, song.id)
                    }
                }
            } finally {
                pendingFavorites--
            }
            if (!saved) toast(R.string.save_failed)
        }
    }

    /** Opens the "Add to playlist" picker. */
    fun pickPlaylist(song: Song) {
        viewModelScope.launch {
            libraryReady.await()
            val label = getApplication<Application>().getString(R.string.favorites)
            val all = withContext(Dispatchers.Default) { library.playlists("", label) }
            dialog = PlaylistDialog.Pick(song, all)
        }
    }

    fun show(next: PlaylistDialog) {
        dialog = next
    }

    fun dismissDialog() {
        dialog = null
    }

    fun addToPlaylist(id: Long, name: String, song: Song) {
        dialog = null
        if (id == FAVORITES_ID) {
            if (song.id in favoriteIds) {
                toast(R.string.already_in, name)
            } else {
                setFavorite(song, true)
                toast(R.string.added_to, name)
            }
            return
        }
        change { add(id, name, song) }
    }

    fun createPlaylist(name: String, song: Song?) {
        dialog = null
        change {
            val id = withContext(Dispatchers.Default) { library.createPlaylist(name) }
            if (id == null) toast(R.string.save_failed) else if (song != null) add(id, name.trim(), song)
        }
    }

    fun renamePlaylist(id: Long, name: String) {
        dialog = null
        change {
            if (!withContext(Dispatchers.Default) { library.renamePlaylist(id, name) }) toast(R.string.save_failed)
        }
    }

    fun deletePlaylist(id: Long) {
        dialog = null
        change {
            if (!withContext(Dispatchers.Default) { library.deletePlaylist(id) }) toast(R.string.save_failed)
        }
    }

    fun removeFromPlaylist(id: Long, song: Song) {
        groupSongs = groupSongs?.filterNot { it.id == song.id }
        change {
            if (!withContext(Dispatchers.Default) { library.removeFromPlaylist(id, song.id) }) {
                toast(R.string.save_failed)
            }
        }
    }

    private suspend fun add(id: Long, name: String, song: Song) {
        when (withContext(Dispatchers.Default) { library.addToPlaylist(id, song.id) }) {
            AddResult.ADDED -> toast(R.string.added_to, name)
            AddResult.ALREADY_THERE -> toast(R.string.already_in, name)
            AddResult.FAILED -> toast(R.string.save_failed)
        }
    }

    private fun change(block: suspend () -> Unit) {
        viewModelScope.launch {
            libraryReady.await()
            changes.withLock { block() }
            refreshFavorites()
            refreshPlaylists()
            if (openGroup is OpenGroup.Playlist) refreshGroup()
        }
    }

    private fun toast(message: Int, vararg values: String) {
        val application = getApplication<Application>()
        Toast.makeText(application, application.getString(message, *values), Toast.LENGTH_SHORT).show()
    }

    fun songFor(mediaId: String): Song? = mediaId.toLongOrNull()?.let(songsById::get)

    fun songFor(id: Long): Song? = songsById[id]

    private fun reload() {
        val previous = loadJob
        loadJob = viewModelScope.launch {
            previous?.cancelAndJoin()
            try {
                val all = withContext(Dispatchers.IO) {
                    val application = getApplication<Application>()
                    val root = application.getString(R.string.internal_storage)
                    readSongs(application.contentResolver, sort, root) { chunk ->
                        withContext(Dispatchers.Main) {
                            if (!indexed && query.isEmpty()) {
                                songs = chunk
                                loading = false
                            }
                        }
                    }
                }
                val byId = withContext(Dispatchers.Default) {
                    library.setSongs(all)
                    all.associateBy { it.id }
                }
                songsById = byId
                indexed = true
                libraryReady.complete(Unit)
                refreshFavorites()
                refreshPlaylists()
                refresh()
                refreshArtists()
                refreshFolders()
                refreshAlbums()
                refreshGroup()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e("Music", "Could not read the music library", error)
                loading = false
                if (artists == null) artists = emptyList()
                if (folders == null) folders = emptyList()
                if (albums == null) albums = emptyList()
                if (playlists == null) playlists = emptyList()
            }
        }
    }

    private fun refresh() {
        if (!indexed) return
        queryJob?.cancel()
        queryJob = viewModelScope.launch {
            val request = query to sort
            val byId = songsById
            val result = withContext(Dispatchers.Default) {
                library.query(request.first, request.second).mapNotNull(byId::get)
            }
            val atTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
            // New search or sort starts at the top; a reload keeps the reader's place.
            if (atTop || (shownFor != null && shownFor != request)) listState.requestScrollToItem(0)
            shownFor = request
            songs = result
            loading = false
        }
    }

    private fun refreshArtists() {
        if (!indexed) return
        artistsJob?.cancel()
        artistsJob = viewModelScope.launch {
            val text = if (tab == LibraryTab.ARTISTS) query else ""
            val unknown = getApplication<Application>().getString(R.string.unknown_artist)
            val result = withContext(Dispatchers.Default) { library.artists(text, unknown) }
            if (artistsShownFor != text) artistListState.requestScrollToItem(0)
            artistsShownFor = text
            artists = result
        }
    }

    private fun refreshFolders() {
        if (!indexed) return
        foldersJob?.cancel()
        foldersJob = viewModelScope.launch {
            val text = if (tab == LibraryTab.FOLDERS) query else ""
            val result = withContext(Dispatchers.Default) { library.folders(text) }
            if (foldersShownFor != text) folderListState.requestScrollToItem(0)
            foldersShownFor = text
            folders = result
        }
    }

    private fun refreshAlbums() {
        if (!indexed) return
        albumsJob?.cancel()
        albumsJob = viewModelScope.launch {
            val text = if (tab == LibraryTab.ALBUMS) query else ""
            val unknown = getApplication<Application>().getString(R.string.unknown_artist)
            val result = withContext(Dispatchers.Default) { library.albums(text, unknown) }
            if (albumsShownFor != text) albumListState.requestScrollToItem(0)
            albumsShownFor = text
            albums = result
        }
    }

    private fun refreshFavorites() {
        if (!indexed) return
        favoritesJob?.cancel()
        favoritesJob = viewModelScope.launch {
            val ids = withContext(Dispatchers.Default) { library.playlistSongs(FAVORITES_ID).toSet() }
            // A newer tap is still being saved; its own refresh follows.
            if (pendingFavorites == 0) favoriteIds = ids
        }
    }

    private fun refreshPlaylists() {
        if (!indexed) return
        playlistsJob?.cancel()
        playlistsJob = viewModelScope.launch {
            val text = if (tab == LibraryTab.PLAYLISTS) query else ""
            val label = getApplication<Application>().getString(R.string.favorites)
            val result = withContext(Dispatchers.Default) { library.playlists(text, label) }
            if (playlistsShownFor != text) playlistListState.requestScrollToItem(0)
            playlistsShownFor = text
            playlists = result
        }
    }

    private fun refreshGroup() {
        val group = openGroup ?: return
        if (!indexed) return
        groupJob?.cancel()
        groupJob = viewModelScope.launch {
            val byId = songsById
            val result = withContext(Dispatchers.Default) {
                when (group) {
                    is OpenGroup.Artist -> library.artistSongs(group.key)
                    is OpenGroup.Folder -> library.folderSongs(group.path)
                    is OpenGroup.Playlist -> library.playlistSongs(group.id)
                    is OpenGroup.Album -> library.albumSongs(group.key)
                }.mapNotNull(byId::get)
            }
            // The artist, folder or album may be gone after a media scan. A playlist may be empty.
            if (result.isEmpty() && group !is OpenGroup.Playlist) closeGroup() else groupSongs = result
        }
    }

    override fun onCleared() {
        player.disconnect()
        getApplication<Application>().contentResolver.unregisterContentObserver(observer)
    }
}
