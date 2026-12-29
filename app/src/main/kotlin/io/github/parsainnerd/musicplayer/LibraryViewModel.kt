package io.github.parsainnerd.musicplayer

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.drop
import kotlin.math.abs
import android.net.Uri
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
import io.github.parsainnerd.musicplayer.playback.BuiltInPreset
import io.github.parsainnerd.musicplayer.playback.PlayerConnection
import io.github.parsainnerd.musicplayer.playback.SoundState
import io.github.parsainnerd.musicplayer.playback.UserPreset
import io.github.parsainnerd.musicplayer.playback.cleanPresetName
import io.github.parsainnerd.musicplayer.playback.nextPresetId
import io.github.parsainnerd.musicplayer.playback.toMediaItem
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
    private val settings = Settings(application)
    var hiddenTabs by mutableStateOf(settings.hiddenTabs)
        private set
    // First used off the main thread, when the songs are indexed.
    private val library by lazy { MusicCore.library(application) }
    // Songs handed over by other apps; they are not in the library.
    private val externalSongs = mutableMapOf<Long, Song>()
    private var externalJob: Job? = null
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
        tabToShow(
            LibraryTab.entries.firstOrNull { it.name == preferences.getString("tab", null) } ?: LibraryTab.TRACKS,
            visibleTabs(hiddenTabs),
        ),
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
    var theme by mutableStateOf(settings.theme)
        private set
    var language by mutableStateOf(settings.language)
        private set
    private var shownLanguage = ""
    var replaySeconds by mutableStateOf(settings.replaySeconds)
        private set
    var crossfadeSeconds by mutableStateOf(settings.crossfadeSeconds)
        private set
    var sound by mutableStateOf(settings.sound)
        private set
    var soundPresets by mutableStateOf(settings.soundPresets)
        private set

    /** Set when the now-playing screen should open, for a file from another app. */
    var openPlayer by mutableStateOf(false)
    val hasExternal get() = externalSongs.isNotEmpty()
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

    fun setTabShown(changed: LibraryTab, shown: Boolean) {
        hiddenTabs = withTabShown(hiddenTabs, changed, shown)
        settings.hiddenTabs = hiddenTabs
        val next = tabToShow(tab, visibleTabs(hiddenTabs))
        if (next != tab) {
            closeGroup()
            selectTab(next)
            // Its search text may have filtered the list while another tab was open.
            search("")
        }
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

    fun chooseLanguage(chosen: AppLanguage) {
        language = chosen
        settings.language = chosen
    }

    /** The screen is now in [code]; names made while reading the library follow it. */
    fun showingLanguage(code: String) {
        val changed = shownLanguage.isNotEmpty() && shownLanguage != code
        shownLanguage = code
        if (changed && started) reload()
    }

    private fun string(id: Int, vararg values: Any): String =
        getApplication<Application>().localized().getString(id, *values)

    fun playNext(song: Song) = enqueue(song, true)

    fun addToQueue(song: Song) = enqueue(song, false)

    private fun enqueue(song: Song, next: Boolean) {
        player.enqueue(song, string(R.string.unknown_artist), next)
        toast(if (next) R.string.will_play_next else R.string.added_to_queue)
    }

    /** Saves the order of a user playlist. */
    fun reorder(id: Long, ordered: List<Song>) {
        groupSongs = ordered
        val ids = ordered.map { it.id }
        change {
            if (!withContext(Dispatchers.Default) { library.reorderPlaylist(id, ids) }) toast(R.string.save_failed)
        }
    }

    /**
     * Plays a file another app asked for. A song of the library plays with its folder
     * as the queue, any other file alone.
     */
    fun openExternal(uri: Uri, permitted: Boolean) {
        externalJob?.cancel()
        externalJob = viewModelScope.launch {
            if (permitted) {
                start()
                withTimeoutOrNull(5_000) { libraryReady.await() }
            }
            val application = getApplication<Application>()
            val byId = songsById
            var known: Song? = null
            var file: Song? = null
            withContext(Dispatchers.IO) {
                val name = fileNameOf(application, uri)
                known = mediaId(uri)?.let(byId::get)?.takeIf { name.isEmpty() || it.fileName == name }
                if (known == null) {
                    file = readExternal(application, uri)
                    val read = file ?: return@withContext
                    known = byId.values.firstOrNull {
                        name.isNotEmpty() && it.fileName == name && read.durationMs > 0 &&
                            abs(it.durationMs - read.durationMs) <= 2_000
                    }
                }
            }
            val song = known ?: file
            if (song == null) {
                toast(R.string.cannot_play)
                return@launch
            }
            val queue = if (song.id < 0) {
                externalSongs[song.id] = song
                listOf(song)
            } else {
                withContext(Dispatchers.Default) { library.folderSongs(song.folderPath).mapNotNull(byId::get) }
                    .ifEmpty { listOf(song) }
            }
            play(song, queue)
            openPlayer = true
        }
    }

    /** The MediaStore id in a media or Files app uri. */
    private fun mediaId(uri: Uri): Long? = when (uri.authority) {
        "media" -> uri.lastPathSegment?.toLongOrNull()?.takeIf { uri.path.orEmpty().contains("/audio/media/") }
        "com.android.providers.media.documents" ->
            uri.lastPathSegment?.takeIf { it.startsWith("audio:") }?.substringAfter(':')?.toLongOrNull()
        else -> null
    }

    fun chooseReplaySeconds(seconds: Int) {
        replaySeconds = seconds
        settings.replaySeconds = seconds
    }

    // The playback service watches the settings and applies the sound at once.
    fun changeSound(change: (SoundState) -> SoundState) {
        val next = change(sound)
        if (next == sound) return
        sound = next
        settings.sound = next
    }

    fun saveSoundPreset(name: String) {
        val preset = UserPreset(nextPresetId(soundPresets), cleanPresetName(name), sound.values)
        keepPresets(soundPresets + preset)
        changeSound { it.withUser(preset) }
    }

    fun overwriteSoundPreset(id: Long) {
        val values = sound.values
        keepPresets(soundPresets.map { if (it.id == id) it.copy(values = values) else it })
        soundPresets.firstOrNull { it.id == id }?.let { preset -> changeSound { it.withUser(preset) } }
    }

    fun renameSoundPreset(id: Long, name: String) =
        keepPresets(soundPresets.map { if (it.id == id) it.copy(name = cleanPresetName(name)) else it })

    fun deleteSoundPreset(preset: UserPreset) {
        keepPresets(soundPresets.filter { it.id != preset.id })
        changeSound {
            if (it.selection == preset.selection) {
                it.copy(selection = BuiltInPreset.CUSTOM.name, customBands = it.values.bands)
            } else {
                it
            }
        }
    }

    private fun keepPresets(presets: List<UserPreset>) {
        soundPresets = presets
        settings.soundPresets = presets
    }

    fun chooseCrossfade(seconds: Int) {
        crossfadeSeconds = seconds
        settings.crossfadeSeconds = seconds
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
        val unknown = string(R.string.unknown_artist)
        playJob?.cancel()
        playJob = viewModelScope.launch {
            val (items, index) = withContext(Dispatchers.Default) {
                shown.map { it.toMediaItem(unknown) } to shown.indexOfFirst { it.id == song.id }
            }
            if (index >= 0) player.play(items, index) else toast(R.string.playback_failed)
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
            val all = loadPlaylists("").filter { it.id >= FAVORITES_ID }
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
        Toast.makeText(getApplication<Application>(), string(message, *values), Toast.LENGTH_SHORT).show()
    }

    fun songFor(mediaId: String): Song? = mediaId.toLongOrNull()?.let(::songFor)

    fun songFor(id: Long): Song? = if (id < 0) externalSongs[id] else songsById[id]

    private fun reload() {
        val previous = loadJob
        loadJob = viewModelScope.launch {
            previous?.cancelAndJoin()
            try {
                val all = withContext(Dispatchers.IO) {
                    val application = getApplication<Application>()
                    val root = string(R.string.internal_storage)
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
            val unknown = string(R.string.unknown_artist)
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
            val unknown = string(R.string.unknown_artist)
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
            val result = loadPlaylists(text)
            if (playlistsShownFor != text) playlistListState.requestScrollToItem(0)
            playlistsShownFor = text
            playlists = result
        }
    }

    private suspend fun loadPlaylists(search: String): List<Playlist> {
        val favorites = string(R.string.favorites)
        val recent = string(R.string.recently_played)
        val most = string(R.string.most_played)
        return withContext(Dispatchers.Default) { library.playlists(search, favorites, recent, most) }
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

    // After every property, which these use.
    init {
        player.onError = { toast(it) }
        viewModelScope.launch {
            MusicCore.history.drop(1).collect {
                refreshPlaylists()
                val open = openGroup
                if (open is OpenGroup.Playlist && open.id < 0) refreshGroup()
            }
        }
    }

    override fun onCleared() {
        player.disconnect()
        getApplication<Application>().contentResolver.unregisterContentObserver(observer)
    }
}
