package io.github.parsainnerd.musicplayer.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import io.github.parsainnerd.musicplayer.MainActivity
import io.github.parsainnerd.musicplayer.R
import kotlin.random.Random

/** Owns the player so music continues with the screen off or the app swiped away. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var covers: CoverBitmapLoader? = null

    override fun onCreate() {
        super.onCreate()
        // Audio renderers only, so R8 can drop the video and text parts of ExoPlayer.
        val audioOnly = RenderersFactory { handler, _, audioListener, _, _ ->
            arrayOf(MediaCodecAudioRenderer(this, MediaCodecSelector.DEFAULT, handler, audioListener))
        }
        // Local files need little buffering.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMsForLocalPlayback(2_000, 15_000, 250, 500)
            .build()
        val player = ExoPlayer.Builder(this, audioOnly)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        // Prepare the next track early for gapless changes.
        player.preloadConfiguration = ExoPlayer.PreloadConfiguration(5_000_000L)
        val preferences = getSharedPreferences("player", MODE_PRIVATE)
        player.repeatMode = preferences.getInt("repeat", Player.REPEAT_MODE_OFF)
        player.shuffleModeEnabled = preferences.getBoolean("shuffle", false)
        player.addListener(object : Player.Listener {
            private var failures = 0

            override fun onPlayerError(error: PlaybackException) {
                // A deleted or damaged file should not stop the queue, but a queue
                // of only such files must not be retried forever with repeat on.
                if (++failures < player.mediaItemCount && player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                } else {
                    player.playWhenReady = false
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (player.playbackState == Player.STATE_READY) failures = 0
                // Stop (also sent when the notification is dismissed) keeps the wish
                // to play. Drop it, so nothing can restart the music by itself.
                if (player.playbackState == Player.STATE_IDLE && player.playerError == null) {
                    player.playWhenReady = false
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                preferences.edit().putInt("repeat", repeatMode).apply()
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                preferences.edit().putBoolean("shuffle", shuffleModeEnabled).apply()
                if (shuffleModeEnabled) shuffleFromCurrent(player)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    failures = 0
                    if (player.shuffleModeEnabled) shuffleFromCurrent(player)
                }
            }
        })

        val loader = CoverBitmapLoader(this)
        covers = loader
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setBitmapLoader(CacheBitmapLoader(loader))
            .build()

        val notification = DefaultMediaNotificationProvider.Builder(this).build()
        notification.setSmallIcon(R.drawable.ic_note)
        setMediaNotificationProvider(notification)
    }

    /** Puts the current song first in the shuffled order, so every other song follows it. */
    private fun shuffleFromCurrent(player: ExoPlayer) {
        val count = player.mediaItemCount
        if (count < 2) return
        val order = IntArray(count) { it }
        for (i in count - 1 downTo 1) {
            val j = Random.nextInt(i + 1)
            order[i] = order[j].also { order[j] = order[i] }
        }
        val current = order.indexOf(player.currentMediaItemIndex)
        order[current] = order[0].also { order[0] = order[current] }
        player.setShuffleOrder(DefaultShuffleOrder(order, Random.nextLong()))
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        session?.let {
            it.player.release()
            it.release()
        }
        session = null
        covers?.release()
        super.onDestroy()
    }
}
