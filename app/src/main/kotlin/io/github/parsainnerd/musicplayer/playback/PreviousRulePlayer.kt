package io.github.parsainnerd.musicplayer.playback

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

/**
 * The player as the media session sees it, so every previous button (app, notification,
 * lock screen, Bluetooth, headset) follows [previousAction]. Speed and pitch belong to
 * the app's equalizer screen, which sets them on the real player; other controllers
 * cannot change them. Main thread only.
 */
@OptIn(UnstableApi::class)
internal class PreviousRulePlayer(player: Player) : ForwardingPlayer(player) {
    private val listeners = mutableListOf<Player.Listener>()

    var replaySeconds = DEFAULT_REPLAY_SECONDS
        set(value) {
            if (field == value) return
            field = value
            // Controllers predict the result of a press, so tell them the new limit.
            val limit = getMaxSeekToPreviousPosition()
            listeners.toList().forEach { it.onMaxSeekToPreviousPositionChanged(limit) }
        }

    override fun addListener(listener: Player.Listener) {
        super.addListener(listener)
        listeners += listener
    }

    override fun removeListener(listener: Player.Listener) {
        super.removeListener(listener)
        listeners -= listener
    }

    // Media3 means "the last position that still goes back", hence one less.
    override fun getMaxSeekToPreviousPosition(): Long = (replaySeconds * 1000L - 1).coerceAtLeast(0L)

    // The notification uses the second call, headsets and the lock screen the first.
    override fun seekToPrevious() = previousPressed()

    override fun seekToPreviousMediaItem() = previousPressed()

    private fun previousPressed() {
        if (currentTimeline.isEmpty) return
        // Follows the shuffled order, wraps with repeat all, and ignores repeat one.
        when (previousAction(currentPosition, replaySeconds, hasPreviousMediaItem())) {
            PreviousAction.PREVIOUS_SONG -> super.seekToPreviousMediaItem()
            PreviousAction.RESTART_SONG -> super.seekTo(0L)
        }
    }

    override fun setPlaybackSpeed(speed: Float) = Unit

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) = Unit
}
