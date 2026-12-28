package io.github.parsainnerd.musicplayer.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.parsainnerd.musicplayer.LibraryViewModel
import io.github.parsainnerd.musicplayer.R
import io.github.parsainnerd.musicplayer.playback.MAX_PITCH
import io.github.parsainnerd.musicplayer.playback.MAX_SPEED
import io.github.parsainnerd.musicplayer.playback.MIN_SPEED
import io.github.parsainnerd.musicplayer.playback.NORMAL_PITCH
import io.github.parsainnerd.musicplayer.playback.NORMAL_SPEED
import io.github.parsainnerd.musicplayer.playback.SPEED_STEP
import io.github.parsainnerd.musicplayer.playback.speedFactor
import java.util.Locale
import kotlin.math.roundToInt

/** Speed and pitch, shown inside the now-playing screen. */
@Composable
internal fun EqualizerView(viewModel: LibraryViewModel, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
        }
        Text(
            stringResource(R.string.equalizer),
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        SoundSlider(
            title = stringResource(R.string.speed),
            shown = stringResource(R.string.speed_value, speedFactor(viewModel.speedPercent)),
            value = viewModel.speedPercent,
            range = MIN_SPEED..MAX_SPEED,
            step = SPEED_STEP,
            onChange = viewModel::chooseSpeed,
        )
        // Isolated, so the sign stays in front of the number in Persian too.
        val pitch = viewModel.pitchSemitones
        val signed = "\u2066" + String.format(Locale.getDefault(), if (pitch == 0) "%d" else "%+d", pitch) + "\u2069"
        SoundSlider(
            title = stringResource(R.string.pitch),
            shown = stringResource(R.string.pitch_value, signed),
            value = pitch,
            range = -MAX_PITCH..MAX_PITCH,
            step = 1,
            onChange = viewModel::choosePitch,
        )
        Button(
            onClick = {
                viewModel.chooseSpeed(NORMAL_SPEED)
                viewModel.choosePitch(NORMAL_PITCH)
            },
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 16.dp),
        ) {
            Text(stringResource(R.string.reset))
        }
    }
}

@Composable
private fun SoundSlider(
    title: String,
    shown: String,
    value: Int,
    range: IntRange,
    step: Int,
    onChange: (Int) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(26.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text(title, fontSize = 17.sp, modifier = Modifier.weight(1f))
                Text(shown, fontSize = 17.sp, color = MaterialTheme.colorScheme.primary)
            }
            IntSlider(value, range, step, title, shown, onChange)
        }
    }
}

/** A slider that stops only on whole multiples of [step] within [range]. */
@Composable
internal fun IntSlider(
    value: Int,
    range: IntRange,
    step: Int,
    label: String,
    shown: String,
    onChange: (Int) -> Unit,
) {
    Slider(
        value = value.toFloat(),
        onValueChange = {
            val chosen = range.first + ((it - range.first) / step).roundToInt() * step
            if (chosen != value) onChange(chosen)
        },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        steps = (range.last - range.first) / step - 1,
        modifier = Modifier.semantics {
            contentDescription = label
            stateDescription = shown
        },
    )
}
