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
    private var changeJob: Job? = null
    private var shownFor: Pair<String, SortOrder>? = null

    val artwork = ArtworkLoader(application)
    val player = PlayerConnection(application)
    val listState = LazyListState()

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

    fun search(text: String) {
        query = text
        refresh()
    }

    fun sortBy(order: SortOrder) {
        sort = order
        preferences.edit().putString("sort", order.name).apply()
        refresh()
    }

    /** Plays [song] with the list as shown (search and sort order) as the queue. */
    fun play(song: Song) {
        val shown = songs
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

    private fun reload() {
        val previous = loadJob
        loadJob = viewModelScope.launch {
            previous?.cancelAndJoin()
            try {
                val all = withContext(Dispatchers.IO) {
                    readSongs(getApplication<Application>().contentResolver, sort) { chunk ->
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
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e("Music", "Could not read the music library", error)
                loading = false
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

    override fun onCleared() {
        player.disconnect()
        getApplication<Application>().contentResolver.unregisterContentObserver(observer)
    }
}
