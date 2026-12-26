package io.github.parsainnerd.musicplayer.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.parsainnerd.musicplayer.core.Song

data class NowPlaying(
    val mediaId: String,
    val title: String,
    val artist: String,
    val showPlay: Boolean,
    val isPlaying: Boolean,
    val shuffle: Boolean,
    val repeatMode: Int,
    val durationMs: Long,
    val canPrevious: Boolean,
    val canNext: Boolean,
)

data class QueueEntry(val title: String, val artist: String)

fun Song.toMediaItem(unknownArtist: String): MediaItem = MediaItem.Builder()
    .setMediaId(id.toString())
    .setUri(contentUri)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist.ifBlank { unknownArtist })
            .setAlbumTitle(album)
            .setDurationMs(durationMs)
            .setArtworkUri(Uri.parse(if (Build.VERSION.SDK_INT >= 29) contentUri else albumArtUri))
            .build(),
    )
    .build()

/**
 * The screen's link to [PlaybackService]. Connected only while the app is visible.
 * State changes come from player events; nothing is polled. Main thread only.
 */
@OptIn(UnstableApi::class)
class PlayerConnection(private val context: Context) : Player.Listener {
    var nowPlaying by mutableStateOf<NowPlaying?>(null)
        private set
    var queue by mutableStateOf<List<QueueEntry>>(emptyList())
        private set
    var currentIndex by mutableStateOf(0)
        private set

    /** Changes when the position may have jumped, so a seek bar reads it again. */
    var positionRevision by mutableStateOf(0)
        private set
    val isConnected get() = controller != null

    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var pending: ((MediaController) -> Unit)? = null

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val connecting = MediaController.Builder(context, token).buildAsync()
        future = connecting
        val main = Handler(Looper.getMainLooper())
        connecting.addListener(
            {
                if (future === connecting) {
                    try {
                        onConnected(connecting.get())
                    } catch (error: Exception) {
                        Log.e("Music", "Could not connect to playback", error)
                        future = null
                    }
                }
            },
            { main.post(it) },
        )
    }

    private fun onConnected(connected: MediaController) {
        controller = connected
        connected.addListener(this)
        readQueue(connected)
        readState(connected)
        positionRevision++
        pending?.invoke(connected)
        pending = null
    }

    fun disconnect() {
        controller?.removeListener(this)
        controller = null
        pending = null
        future?.let { MediaController.releaseFuture(it) }
        future = null
    }

    /** Runs [action] now, or as soon as the connection is ready. */
    private fun withController(action: (MediaController) -> Unit) {
        val ready = controller
        if (ready != null) {
            action(ready)
        } else {
            pending = action
            connect()
        }
    }

    fun play(items: List<MediaItem>, index: Int) = withController {
        it.setMediaItems(items, index, 0L)
        it.prepare()
        it.play()
    }

    fun playPause() = withController { Util.handlePlayPauseButtonAction(it) }

    fun previous() = withController { it.seekToPrevious() }

    fun next() = withController { it.seekToNext() }

    /** The playback position, or null while not connected. */
    fun position(): Long? = controller?.currentPosition

    fun seekTo(positionMs: Long) = withController { it.seekTo(positionMs) }

    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    /** Off, all, one, and off again. */
    fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun jumpTo(index: Int) = withController {
        if (index < it.mediaItemCount) {
            it.seekTo(index, 0L)
            it.prepare()
            it.play()
        }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.contains(Player.EVENT_TIMELINE_CHANGED)) readQueue(player)
        readState(player)
        if (events.containsAny(Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_IS_PLAYING_CHANGED)) {
            positionRevision++
        }
    }

    private fun readQueue(player: Player) {
        queue = List(player.mediaItemCount) {
            val metadata = player.getMediaItemAt(it).mediaMetadata
            QueueEntry(metadata.title?.toString().orEmpty(), metadata.artist?.toString().orEmpty())
        }
    }

    private fun readState(player: Player) {
        currentIndex = player.currentMediaItemIndex
        nowPlaying = player.currentMediaItem?.let {
            NowPlaying(
                mediaId = it.mediaId,
                title = it.mediaMetadata.title?.toString().orEmpty(),
                artist = it.mediaMetadata.artist?.toString().orEmpty(),
                showPlay = Util.shouldShowPlayButton(player),
                isPlaying = player.isPlaying,
                shuffle = player.shuffleModeEnabled,
                repeatMode = player.repeatMode,
                // Not known until the file is prepared; the library's value fills in.
                durationMs = player.duration.takeIf { ms -> ms > 0 } ?: it.mediaMetadata.durationMs ?: 0L,
                canPrevious = player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS),
                canNext = player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT),
            )
        }
    }
}
