package io.github.parsainnerd.musicplayer.playback

import io.github.parsainnerd.musicplayer.localized
import io.github.parsainnerd.musicplayer.R
import androidx.media3.common.PlaybackException
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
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
    val speed: Float,
)

data class QueueEntry(val title: String, val artist: String)

private const val NO_ARTIST = "noArtist"

fun Song.toMediaItem(unknownArtist: String): MediaItem = mediaItem(toArgs(unknownArtist))

/** What a media item is made of, in a form a session command can carry. */
internal fun Song.toArgs(unknownArtist: String) = Bundle().also {
    it.putString("id", id.toString())
    it.putString("uri", contentUri)
    it.putString("title", title)
    it.putString("artist", artist.ifBlank { unknownArtist })
    it.putBoolean(NO_ARTIST, artist.isBlank())
    it.putString("album", album)
    it.putLong("duration", durationMs)
    // A file from another app has its cover inside, which the player reads itself.
    if (id >= 0) it.putString("art", if (Build.VERSION.SDK_INT >= 29) contentUri else albumArtUri)
}

internal fun mediaItem(args: Bundle): MediaItem = MediaItem.Builder()
    .setMediaId(args.getString("id").orEmpty())
    .setUri(args.getString("uri"))
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(args.getString("title"))
            .setArtist(args.getString("artist"))
            .setAlbumTitle(args.getString("album"))
            .setDurationMs(args.getLong("duration").takeIf { it > 0 })
            .setArtworkUri(args.getString("art")?.let(Uri::parse))
            .setExtras(Bundle().apply { putBoolean(NO_ARTIST, args.getBoolean(NO_ARTIST)) })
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

    /** The service's sleep timer; off while not connected. */
    var sleep by mutableStateOf(SleepState())
        private set

    /** Changes when the position may have jumped, so a seek bar reads it again. */
    var positionRevision by mutableStateOf(0)
        private set
    val isConnected get() = controller != null

    /** Told, with a message, when something could not be played or done. */
    var onError: (Int) -> Unit = {}

    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var pending: ((MediaController) -> Unit)? = null

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val connecting = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
                    sleep = extras.toSleepState()
                }

                // A dead connection would swallow every tap; the next one reconnects.
                override fun onDisconnected(controller: MediaController) {
                    if (this@PlayerConnection.controller === controller) {
                        disconnect()
                        nowPlaying = null
                        queue = emptyList()
                    }
                }
            })
            .buildAsync()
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
                        if (pending != null) onError(R.string.playback_failed)
                        pending = null
                    }
                }
            },
            { main.post(it) },
        )
    }

    private fun onConnected(connected: MediaController) {
        controller = connected
        connected.addListener(this)
        sleep = connected.sessionExtras.toSleepState()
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
        sleep = SleepState()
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
        // The controller silently ignores what it is not allowed to do, so ask first.
        if (!it.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS) ||
            !it.isCommandAvailable(Player.COMMAND_PLAY_PAUSE)
        ) {
            Log.e("Music", "Playback commands are not available")
            onError(R.string.playback_failed)
            return@withController
        }
        it.setMediaItems(items, index, 0L)
        it.prepare()
        it.play()
    }

    /** Puts [song] after the current one, or at the end. An empty queue starts it. */
    fun enqueue(song: Song, unknownArtist: String, next: Boolean) = withController {
        val args = song.toArgs(unknownArtist).apply { putBoolean(QUEUE_NEXT, next) }
        send(it, QUEUE_COMMAND, args)
    }

    override fun onPlayerError(error: PlaybackException) = onError(R.string.cannot_play)

    /** A session command whose failure is reported. */
    private fun send(to: MediaController, action: String, args: Bundle) {
        val result = to.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), args)
        val main = Handler(Looper.getMainLooper())
        result.addListener(
            {
                val done = try {
                    result.get().resultCode == SessionResult.RESULT_SUCCESS
                } catch (error: Exception) {
                    Log.e("Music", "Session command failed", error)
                    false
                }
                if (!done) onError(R.string.playback_failed)
            },
            { main.post(it) },
        )
    }

    fun playPause() = withController { Util.handlePlayPauseButtonAction(it) }

    fun previous() = withController { it.seekToPrevious() }

    fun next() = withController { it.seekToNext() }

    /** [choice] is minutes, [SLEEP_OFF] or [SLEEP_END_OF_SONG]. */
    fun setSleepTimer(choice: Int) = withController {
        val args = Bundle().apply { putInt(SLEEP_CHOICE, choice) }
        send(it, SLEEP_COMMAND, args)
    }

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

    /** "Unknown" follows the app's language, also for items queued before a change. */
    private fun artistOf(metadata: MediaMetadata): String =
        if (metadata.extras?.getBoolean(NO_ARTIST) == true) {
            context.localized().getString(R.string.unknown_artist)
        } else {
            metadata.artist?.toString().orEmpty()
        }

    private fun readQueue(player: Player) {
        val unknown = context.localized().getString(R.string.unknown_artist)
        queue = List(player.mediaItemCount) {
            val metadata = player.getMediaItemAt(it).mediaMetadata
            val artist = if (metadata.extras?.getBoolean(NO_ARTIST) == true) {
                unknown
            } else {
                metadata.artist?.toString().orEmpty()
            }
            QueueEntry(metadata.title?.toString().orEmpty(), artist)
        }
    }

    private fun readState(player: Player) {
        currentIndex = player.currentMediaItemIndex
        nowPlaying = player.currentMediaItem?.let {
            NowPlaying(
                mediaId = it.mediaId,
                title = it.mediaMetadata.title?.toString().orEmpty(),
                artist = artistOf(it.mediaMetadata),
                showPlay = Util.shouldShowPlayButton(player),
                isPlaying = player.isPlaying,
                shuffle = player.shuffleModeEnabled,
                repeatMode = player.repeatMode,
                // Not known until the file is prepared; the library's value fills in.
                durationMs = player.duration.takeIf { ms -> ms > 0 } ?: it.mediaMetadata.durationMs ?: 0L,
                canPrevious = player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS),
                canNext = player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT),
                speed = player.playbackParameters.speed,
            )
        }
    }
}
