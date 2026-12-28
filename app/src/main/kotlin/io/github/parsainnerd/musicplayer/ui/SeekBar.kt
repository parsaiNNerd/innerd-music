package io.github.parsainnerd.musicplayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.parsainnerd.musicplayer.R
import io.github.parsainnerd.musicplayer.playback.NowPlaying
import io.github.parsainnerd.musicplayer.playback.PlayerConnection
import kotlinx.coroutines.delay

/**
 * The only reader of the playback position. It updates only while this is on screen,
 * music is playing and the app is visible, and recomposes nothing but itself.
 */
@Composable
internal fun SeekBar(
    player: PlayerConnection,
    playing: NowPlaying,
    /** Hears every position the bar reads or seeks to. */
    onPosition: (Long) -> Unit = {},
    /** A time after the given one that the bar should also wake at. */
    nextMoment: (Long) -> Long? = { null },
) {
    var position by remember { mutableStateOf(0L) }
    var dragged by remember(playing.mediaId) { mutableStateOf<Float?>(null) }
    val report by rememberUpdatedState(onPosition)
    val moment by rememberUpdatedState(nextMoment)
    LaunchedEffect(playing.mediaId, playing.isPlaying, playing.speed, player.positionRevision) {
        while (true) {
            // Null after the app is hidden: the connection is gone and the loop ends.
            val now = player.position() ?: break
            position = now
            report(now)
            if (!playing.isPlaying) break
            // Wake at the next half second; the player offers no position events.
            val halfSecond = 500 - now % 500
            val next = moment(now)
            val wait = if (next == null) halfSecond else (next - now).coerceIn(1L, halfSecond)
            // These are times in the song; at another speed they pass faster or slower.
            delay((wait / playing.speed).toLong().coerceAtLeast(1L))
        }
    }

    val duration = playing.durationMs.coerceAtLeast(0L)
    val fraction = dragged ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val shown = dragged?.let { (it * duration).toLong() } ?: position.coerceIn(0L, duration)
    val length by rememberUpdatedState(duration)
    fun seek(to: Float) {
        if (length <= 0) return
        position = (to * length).toLong()
        report(position)
        player.seekTo(position)
    }

    val active = MaterialTheme.colorScheme.onBackground
    val label = stringResource(R.string.seek)
    LeftToRight {
    Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(32.dp)
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    setProgress {
                        seek(it.coerceIn(0f, 1f))
                        true
                    }
                }
                .pointerInput(playing.mediaId) {
                    val inset = 7.dp.toPx()
                    fun at(x: Float) = ((x - inset) / (size.width - 2 * inset)).coerceIn(0f, 1f)
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        dragged = at(down.position.x)
                        val released = drag(down.id) {
                            it.consume()
                            dragged = at(it.position.x)
                        }
                        if (released) dragged?.let(::seek)
                        dragged = null
                    }
                },
        ) {
            val inset = 7.dp.toPx()
            val y = size.height / 2
            val x = inset + (size.width - 2 * inset) * fraction
            val stroke = 3.dp.toPx()
            drawLine(active.copy(alpha = 0.25f), Offset(inset, y), Offset(size.width - inset, y), stroke, StrokeCap.Round)
            drawLine(active, Offset(inset, y), Offset(x, y), stroke, StrokeCap.Round)
            drawCircle(active, inset, Offset(x, y))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            Text(formatDuration(shown), color = muted, fontSize = 12.sp)
            Text(formatDuration(duration), color = muted, fontSize = 12.sp)
        }
    }
    }
}
