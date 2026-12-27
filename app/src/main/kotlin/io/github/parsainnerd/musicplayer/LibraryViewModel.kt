package io.github.parsainnerd.musicplayer

import android.app.Application
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.parsainnerd.musicplayer.core.ArtistGroup
import io.github.parsainnerd.musicplayer.core.FolderGroup
import io.github.parsainnerd.musicplayer.core.Song
import io.github.parsainnerd.musicplayer.core.SongLibrary
import io.github.parsainnerd.musicplayer.core.SortOrder
import io.github.parsainnerd.musicplayer.playback.PlayerConnection
import io.github.parsainnerd.musicplayer.playback.toMediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val library by lazy { SongLibrary() }
    // Observable, so the mini-player finds its cover once the library has loaded.
    private var songsById by mutableStateOf(emptyMap<Long, Song>())
    private var playJob: Job? = null
    private var indexed = false
    private var started = false
    private var loadJob: Job? = null
    private var queryJob: Job? = null
    private var artistsJob: Job? = null
    private var foldersJob: Job? = null
    private var groupJob: Job? = null
    private var changeJob: Job? = null
    private var shownFor: Pair<String, SortOrder>? = null
    private var artistsShownFor = ""
    private var foldersShownFor = ""

    val artwork = ArtworkLoader(application)
    val player = PlayerConnection(application)
    val listState = LazyListState()
    val artistListState = LazyListState()
    val folderListState = LazyListState()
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
    var sort by mutableStateOf(
        SortOrder.entries.firstOrNull { it.name == preferences.getString("sort", null) } ?: SortOrder.TITLE,
    )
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
        preferences.edit().putString("sort", order.name).apply()
        refresh()
    }

    /** Plays [song] with the list as shown (search and sort order) as the queue. */
    fun play(song: Song) = play(song, songs)

    /** Plays [song] with the songs of the open artist or folder as the queue. */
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
                refresh()
                refreshArtists()
                refreshFolders()
                refreshGroup()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e("Music", "Could not read the music library", error)
                loading = false
                if (artists == null) artists = emptyList()
                if (folders == null) folders = emptyList()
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
                }.mapNotNull(byId::get)
            }
            // The artist or folder may be gone after a media scan.
            if (result.isEmpty()) closeGroup() else groupSongs = result
        }
    }

    override fun onCleared() {
        player.disconnect()
        getApplication<Application>().contentResolver.unregisterContentObserver(observer)
    }
}
