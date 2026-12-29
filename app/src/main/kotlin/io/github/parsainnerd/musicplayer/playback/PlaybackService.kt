package io.github.parsainnerd.musicplayer.playback

import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors
import io.github.parsainnerd.musicplayer.MusicCore
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.DefaultAudioSink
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
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.parsainnerd.musicplayer.MainActivity
import io.github.parsainnerd.musicplayer.R
import io.github.parsainnerd.musicplayer.Settings
import kotlin.random.Random

/** Owns the player so music continues with the screen off or the app swiped away. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    // The real player; the session sees it through [PreviousRulePlayer].
    private var exo: ExoPlayer? = null
    private var stopWatchingSettings: (() -> Unit)? = null
    private var covers: CoverBitmapLoader? = null
    private val equalizer = EqProcessor()
    private val effects = DeviceEffects()
    private val tailEqualizer = EqProcessor()
    private var crossfader: Crossfader? = null

    // Lives here, so it runs with the screen off and the app swiped away. The player
    // keeps the phone awake while playing, so no alarm or wake lock of our own.
    private val sleep = SleepTimer()
    private val handler = Handler(Looper.getMainLooper())
    private val sleepTick = Runnable { runSleepTimer() }
    private val counter = PlayCounter()
    private val countTick = Runnable { runPlayCounter() }
    // Writing the history waits for the disk, so not on the main thread.
    private val recorder = Executors.newSingleThreadExecutor()

    override fun onCreate() {
        super.onCreate()
        val player = buildPlayer(equalizer, ownsAudioFocus = true)
        // Known from the start, so the effects can be attached before anything plays.
        player.audioSessionId = Util.generateAudioSessionId(this)
        effects.probe(player.audioSessionId)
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

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                val changed = if (playWhenReady) {
                    sleep.onPlayPressed(SystemClock.elapsedRealtime())
                } else {
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && sleep.onSongEnded()
                }
                if (changed) applySleepTimer()
            }

            // Before the music comes back by itself after an interruption, apply a time
            // that ran out meanwhile.
            override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
                if (playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE) runSleepTimer()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                runSleepTimer()
                runPlayCounter()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                // The last song of a queue may end without the pause above.
                if (player.playbackState == Player.STATE_ENDED && sleep.onSongEnded()) {
                    player.playWhenReady = false
                    applySleepTimer()
                }
                if (player.playbackState == Player.STATE_READY) failures = 0
                // Stop (also sent when the notification is dismissed) keeps the wish
                // to play. Drop it, so nothing can restart the music by itself.
                if (player.playbackState == Player.STATE_IDLE && player.playerError == null) {
                    player.playWhenReady = false
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                val sound = Settings(this@PlaybackService).sound
                effects.apply(audioSessionId, sound.enabled, sound.values)
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                preferences.edit().putInt("repeat", repeatMode).apply()
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                preferences.edit().putBoolean("shuffle", shuffleModeEnabled).apply()
                if (shuffleModeEnabled) shuffleFromCurrent(player)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                counter.newSong()
                runPlayCounter()
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    failures = 0
                    if (player.shuffleModeEnabled) shuffleFromCurrent(player)
                }
            }
        })

        exo = player
        // The second player shares the audio session, so the effects cover it too.
        val fader = Crossfader(
            player,
            handler,
            createTail = {
                buildPlayer(tailEqualizer, ownsAudioFocus = false).also {
                    it.audioSessionId = player.audioSessionId
                }
            },
            stopsAtEndOfSong = { sleep.state.endOfSong },
        )
        player.addListener(fader)
        crossfader = fader
        // Saved choices apply now, and again the moment they change on screen.
        val outer = PreviousRulePlayer(player)
        val settings = Settings(this)
        val applySaved = {
            outer.replaySeconds = settings.replaySeconds
            val sound = settings.sound
            player.playbackParameters = PlaybackParameters(
                speedFactor(sound.values.speedPercent),
                pitchFactor(sound.values.pitchSemitones),
            )
            listOf(equalizer, tailEqualizer).forEach {
                it.gains = if (sound.enabled) sound.values.bands else FLAT_BANDS
                it.clearVoice = sound.enabled && sound.values.clearVoice
            }
            fader.parameters = player.playbackParameters
            fader.seconds = settings.crossfadeSeconds
            effects.apply(player.audioSessionId, sound.enabled, sound.values)
        }
        applySaved()
        stopWatchingSettings = settings.watch(applySaved)

        val loader = CoverBitmapLoader(this)
        covers = loader
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, outer)
            .setSessionActivity(openApp)
            .setBitmapLoader(CacheBitmapLoader(loader))
            .setCallback(SessionCallback())
            .build()

        val notification = DefaultMediaNotificationProvider.Builder(this).build()
        notification.setSmallIcon(R.drawable.ic_note)
        setMediaNotificationProvider(notification)
    }

    /** The main player and the crossfade's second one differ only in audio focus. */
    private fun buildPlayer(processor: EqProcessor, ownsAudioFocus: Boolean): ExoPlayer {
        // Audio renderers only, so R8 can drop the video and text parts of ExoPlayer.
        val audioOnly = RenderersFactory { handler, _, audioListener, _, _ ->
            val sink = DefaultAudioSink.Builder(this).setAudioProcessors(arrayOf(processor)).build()
            arrayOf(MediaCodecAudioRenderer(this, MediaCodecSelector.DEFAULT, handler, audioListener, sink))
        }
        // Local files need little buffering.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMsForLocalPlayback(2_000, 15_000, 250, 500)
            .build()
        return ExoPlayer.Builder(this, audioOnly)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ ownsAudioFocus,
            )
            .setHandleAudioBecomingNoisy(ownsAudioFocus)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
    }

    private inner class SessionCallback : MediaSession.Callback {
        // Never build on super.onConnect: in Media3 1.11 it is a placeholder with no
        // commands at all, so every play request would be ignored without an error.
        override fun onConnectAsync(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.ConnectionResult> {
            // Other apps and the system keep Media3's own defaults.
            if (controller.packageName != packageName) return super.onConnectAsync(session, controller)
            return Futures.immediateFuture(
                MediaSession.ConnectionResult.accept(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        .add(SessionCommand(SLEEP_COMMAND, Bundle.EMPTY))
                        .add(SessionCommand(QUEUE_COMMAND, Bundle.EMPTY))
                        .build(),
                    MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS,
                ),
            )
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            val own = controller.packageName == packageName
            when {
                own && customCommand.customAction == SLEEP_COMMAND -> {
                    sleep.choose(args.getInt(SLEEP_CHOICE, SLEEP_OFF), SystemClock.elapsedRealtime())
                    applySleepTimer()
                }
                own && customCommand.customAction == QUEUE_COMMAND ->
                    enqueue(checkNotNull(exo), mediaItem(args), args.getBoolean(QUEUE_NEXT))
                else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private fun enqueue(player: ExoPlayer, item: MediaItem, next: Boolean) {
        val count = player.mediaItemCount
        if (count == 0) {
            player.setMediaItem(item)
            player.prepare()
            player.play()
            return
        }
        // The shuffled order as it is now; the player would place a new item at random.
        val timeline = player.currentTimeline
        val order = ArrayList<Int>(count)
        var index = timeline.getFirstWindowIndex(true)
        while (index != C.INDEX_UNSET) {
            order += index
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, true)
        }
        val current = player.currentMediaItemIndex
        val at = if (next) current + 1 else count
        player.addMediaItem(at, item)
        if (player.shuffleModeEnabled) {
            val moved = insertIntoOrder(order, current, at, next)
            player.setShuffleOrder(DefaultShuffleOrder(moved, Random.nextLong()))
        }
    }

    private fun runPlayCounter() {
        handler.removeCallbacks(countTick)
        val player = session?.player ?: return
        val id = player.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        val step = counter.update(SystemClock.elapsedRealtime(), player.isPlaying, player.duration)
        if (step.count) {
            val context = applicationContext
            recorder.execute {
                if (MusicCore.library(context).recordPlay(id)) MusicCore.history.update { it + 1 }
            }
        }
        step.delayMs?.let { handler.postDelayed(countTick, it) }
    }

    /** After the timer changed: tells the player and the screen, and reschedules. */
    private fun applySleepTimer() {
        val session = session ?: return
        exo?.pauseAtEndOfMediaItems = sleep.state.endOfSong
        session.setSessionExtras(sleep.state.toBundle())
        runSleepTimer()
        // "End of current song" leaves no next song to fade into.
        crossfader?.schedule()
    }

    /** Fades, pauses or waits, as the timer says. One delayed message, no polling. */
    private fun runSleepTimer() {
        handler.removeCallbacks(sleepTick)
        val session = session ?: return
        val player = session.player
        val step = sleep.step(SystemClock.elapsedRealtime(), player.isPlaying)
        if (step.pause) {
            // Also clears "play when ready" during a call, so nothing resumes by itself.
            player.pause()
            session.setSessionExtras(sleep.state.toBundle())
        }
        // After the pause, so the end of the fade is not heard at full volume.
        crossfader?.volume = step.volume
        step.delayMs?.let { handler.postDelayed(sleepTick, it) }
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
        handler.removeCallbacks(sleepTick)
        handler.removeCallbacks(countTick)
        recorder.shutdown()
        stopWatchingSettings?.invoke()
        stopWatchingSettings = null
        effects.release()
        crossfader?.release()
        crossfader = null
        exo = null
        session?.let {
            it.player.release()
            it.release()
        }
        session = null
        covers?.release()
        super.onDestroy()
    }
}
