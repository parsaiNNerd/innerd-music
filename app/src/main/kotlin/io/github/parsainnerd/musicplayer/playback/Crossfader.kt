package io.github.parsainnerd.musicplayer.playback

import android.os.Handler
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

private const val TICK_MS = 40L

/**
 * Crossfade with two players. [main] is the one the session shows: near the end of a song
 * it moves to the next one and fades it in, while [createTail]'s player, made ready just
 * before, plays the rest of the outgoing song and fades it out. The tail has no audio focus
 * of its own, so anything that pauses or moves [main] ends the fade at once. Main thread.
 */
@OptIn(UnstableApi::class)
internal class Crossfader(
    private val main: ExoPlayer,
    private val handler: Handler,
    private val createTail: () -> ExoPlayer,
    private val stopsAtEndOfSong: () -> Boolean,
) : Player.Listener {
    private var tail: ExoPlayer? = null
    private var preparedFor: MediaItem? = null
    private var preparedAt = 0L
    private var fadeMs = 0L
    private var handingOver = false
    private val tick = Runnable { run() }
    private val fading get() = fadeMs > 0

    var seconds = 0
        set(value) {
            if (field == value) return
            field = value
            cancel()
            if (value == 0) {
                tail?.release()
                tail = null
            }
            schedule()
        }

    /** The volume without any fade; the sleep timer lowers it. */
    var volume = 1f
        set(value) {
            field = value
            applyVolume()
        }

    var parameters = PlaybackParameters.DEFAULT
        set(value) {
            field = value
            tail?.playbackParameters = value
        }

    /** Looks again at what is due. */
    fun schedule() {
        handler.removeCallbacks(tick)
        if (handingOver) return
        handler.post(tick)
    }

    private fun run() {
        handler.removeCallbacks(tick)
        if (fading) {
            val progress = main.currentPosition.toFloat() / fadeMs
            if (progress >= 1f || tail?.playbackState == Player.STATE_ENDED) {
                cancel()
                schedule()
            } else {
                applyVolume()
                handler.postDelayed(tick, TICK_MS)
            }
            return
        }
        if (seconds == 0 || !main.isPlaying) return
        val item = main.currentMediaItem ?: return
        val next = main.nextMediaItemIndex
        val allowed = mayCrossfade(
            main.repeatMode == Player.REPEAT_MODE_ONE,
            next != C.INDEX_UNSET && next != main.currentMediaItemIndex,
            stopsAtEndOfSong(),
        )
        if (!allowed) {
            cancel()
            return
        }
        val duration = main.duration
        if (duration == C.TIME_UNSET) return
        val speed = main.playbackParameters.speed
        val nextDuration = main.getMediaItemAt(next).mediaMetadata.durationMs ?: 0L
        val window = fadeWindowMs(seconds, speed, duration, nextDuration)
        when (val step = fadeStep(main.currentPosition, duration, window, speed)) {
            FadeStep.None -> Unit
            is FadeStep.Wait -> {
                if (step.prepare) prepare(item, duration - window)
                handler.postDelayed(tick, step.delayMs)
            }
            FadeStep.Start -> start(item, window, duration - window)
        }
    }

    private fun prepare(item: MediaItem, positionMs: Long) {
        if (preparedFor == item && preparedAt == positionMs) return
        val player = tail ?: createTail().also { created ->
            created.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    Log.w("Music", "No crossfade: the second player failed", error)
                    cancel()
                }
            })
            tail = created
        }
        player.playWhenReady = false
        player.playbackParameters = parameters
        player.volume = volume
        player.setMediaItem(item, positionMs)
        player.prepare()
        preparedFor = item
        preparedAt = positionMs
    }

    private fun start(item: MediaItem, window: Long, positionMs: Long) {
        val player = tail
        // Not ready in time: the songs simply follow each other without a gap.
        if (player == null || preparedFor != item || preparedAt != positionMs ||
            player.playbackState != Player.STATE_READY
        ) {
            // A fade changed at the last moment still gets a chance while it is not late.
            prepare(item, positionMs)
            handler.postDelayed(tick, TICK_MS)
            return
        }
        fadeMs = window
        preparedFor = null
        player.volume = volume
        player.play()
        main.volume = 0f
        handingOver = true
        main.seekToNextMediaItem()
        handingOver = false
        handler.postDelayed(tick, TICK_MS)
    }

    private fun applyVolume() {
        if (fading) {
            val progress = main.currentPosition.toFloat() / fadeMs
            main.volume = volume * fadeInGain(progress)
            tail?.volume = volume * fadeOutGain(progress)
        } else {
            main.volume = volume
        }
    }

    /** Drops a running or prepared fade and gives [main] its full volume back. */
    fun cancel() {
        handler.removeCallbacks(tick)
        fadeMs = 0
        preparedFor = null
        tail?.let {
            it.playWhenReady = false
            it.stop()
            it.clearMediaItems()
        }
        main.volume = volume
    }

    private fun restart() {
        cancel()
        schedule()
    }

    fun release() {
        main.removeListener(this)
        handler.removeCallbacks(tick)
        tail?.release()
        tail = null
    }

    // A skip, a seek or a new queue is instant. Our own handover is not one of those.
    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (handingOver) return
        if (reason == Player.DISCONTINUITY_REASON_SEEK ||
            reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION ||
            reason == Player.DISCONTINUITY_REASON_REMOVE ||
            reason == Player.DISCONTINUITY_REASON_SKIP
        ) {
            restart()
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (!handingOver && reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) restart()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady) cancel()
    }

    override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
        if (playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) cancel()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) cancel()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) = schedule()

    override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = schedule()

    override fun onRepeatModeChanged(repeatMode: Int) = schedule()

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = schedule()

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = schedule()
}
