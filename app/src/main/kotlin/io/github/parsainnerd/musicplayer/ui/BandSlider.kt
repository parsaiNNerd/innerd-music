package io.github.parsainnerd.musicplayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.parsainnerd.musicplayer.playback.MAX_BAND_GAIN
import kotlin.math.roundToInt

/** A vertical slider for one band. Drag to change; double-tap returns to 0 dB. */
@Composable
internal fun BandSlider(
    gain: Int,
    enabled: Boolean,
    label: String,
    shown: String,
    resetLabel: String,
    onChange: (Int) -> Unit,
) {
    val change by rememberUpdatedState(onChange)
    val accent = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else 0.4f)
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)
    val limit = MAX_BAND_GAIN.toFloat()
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(180.dp)
            .semantics {
                contentDescription = label
                stateDescription = shown
                progressBarRangeInfo = ProgressBarRangeInfo(gain.toFloat(), -limit..limit, 2 * MAX_BAND_GAIN - 1)
                if (enabled) {
                    setProgress {
                        change(it.roundToInt().coerceIn(-MAX_BAND_GAIN, MAX_BAND_GAIN))
                        true
                    }
                    customActions = listOf(
                        CustomAccessibilityAction(resetLabel) {
                            change(0)
                            true
                        },
                    )
                } else {
                    disabled()
                }
            }
            .pointerInput(enabled) {
                if (enabled) detectTapGestures(onDoubleTap = { change(0) })
            }
            // Takes the vertical drag, so the page does not scroll meanwhile.
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectVerticalDragGestures { pointer, _ ->
                    pointer.consume()
                    val inset = 10.dp.toPx()
                    val down = ((pointer.position.y - inset) / (size.height - 2 * inset)).coerceIn(0f, 1f)
                    change((limit - down * 2 * limit).roundToInt())
                }
            },
    ) {
        val inset = 10.dp.toPx()
        val x = size.width / 2
        val middle = size.height / 2
        val y = middle - gain / limit * (middle - inset)
        val stroke = 4.dp.toPx()
        drawLine(track, Offset(x, inset), Offset(x, size.height - inset), stroke, StrokeCap.Round)
        drawLine(track, Offset(x - inset, middle), Offset(x + inset, middle), 1.dp.toPx())
        drawLine(accent, Offset(x, middle), Offset(x, y), stroke, StrokeCap.Round)
        drawCircle(accent, inset, Offset(x, y))
    }
}
