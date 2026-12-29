package io.github.parsainnerd.musicplayer.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Switch
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.parsainnerd.musicplayer.playback.BAND_FREQUENCIES
import io.github.parsainnerd.musicplayer.playback.DeviceEffects
import io.github.parsainnerd.musicplayer.playback.EffectKind
import io.github.parsainnerd.musicplayer.playback.EffectSetting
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
import io.github.parsainnerd.musicplayer.playback.SPEED_STEP
import io.github.parsainnerd.musicplayer.playback.speedFactor
import java.util.Locale
import kotlin.math.roundToInt

/** The equalizer, effects, speed and pitch, shown inside the now-playing screen. */
@Composable
internal fun EqualizerView(viewModel: LibraryViewModel, onClose: () -> Unit) {
    val sound = viewModel.sound
    val values = sound.values
    val switchLabel = stringResource(R.string.equalizer)
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
        }
        Text(
            switchLabel,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
        Switch(
            checked = sound.enabled,
            onCheckedChange = { on -> viewModel.changeSound { it.copy(enabled = on) } },
            modifier = Modifier.semantics { contentDescription = switchLabel },
        )
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        PresetChips(viewModel)
        Bands(viewModel)
        ClearVoice(viewModel)
        Effects(viewModel)
        SoundSlider(
            title = stringResource(R.string.speed),
            shown = stringResource(R.string.speed_value, speedFactor(values.speedPercent)),
            value = values.speedPercent,
            range = MIN_SPEED..MAX_SPEED,
            step = SPEED_STEP,
            onChange = { chosen -> viewModel.changeSound { it.edited(it.values.copy(speedPercent = chosen)) } },
        )
        val pitch = values.pitchSemitones
        SoundSlider(
            title = stringResource(R.string.pitch),
            shown = stringResource(R.string.pitch_value, signed(pitch)),
            value = pitch,
            range = -MAX_PITCH..MAX_PITCH,
            step = 1,
            onChange = { chosen -> viewModel.changeSound { it.edited(it.values.copy(pitchSemitones = chosen)) } },
        )
        Button(
            onClick = { viewModel.changeSound { it.reset() } },
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 16.dp),
        ) {
            Text(stringResource(R.string.reset))
        }
    }
}

/** Isolated, so the sign stays in front of the number in Persian too. */
private fun signed(number: Int): String =
    "\u2066" + String.format(Locale.getDefault(), if (number == 0) "%d" else "%+d", number) + "\u2069"

@Composable
private fun frequencyLabel(hertz: Int): String {
    if (hertz < 1000) return stringResource(R.string.band_hz, hertz)
    val thousands = hertz / 1000f
    val number = String.format(Locale.getDefault(), if (hertz % 1000 == 0) "%.0f" else "%.1f", thousands)
    return stringResource(R.string.band_khz, number)
}

/** Low to high from left to right in both languages, like other frequency scales. */
@Composable
private fun Bands(viewModel: LibraryViewModel) {
    val sound = viewModel.sound
    val resetLabel = stringResource(R.string.reset_band)
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(26.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        LeftToRight {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 14.dp)) {
                BAND_FREQUENCIES.forEachIndexed { index, hertz ->
                    val gain = sound.values.bands[index]
                    val shown = stringResource(R.string.db_value, signed(gain))
                    val frequency = frequencyLabel(hertz)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(shown, fontSize = 12.sp, maxLines = 1, color = MaterialTheme.colorScheme.primary)
                        BandSlider(gain, sound.enabled, frequency, shown, resetLabel) { chosen ->
                            viewModel.changeSound { it.withBand(index, chosen) }
                        }
                        Text(
                            frequency,
                            fontSize = 11.sp,
                            maxLines = 1,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ClearVoice(viewModel: LibraryViewModel) {
    val sound = viewModel.sound
    val title = stringResource(R.string.clear_voice)
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(26.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, fontSize = 17.sp)
                Text(
                    stringResource(R.string.clear_voice_explained),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = sound.values.clearVoice,
                enabled = sound.enabled,
                onCheckedChange = { on -> viewModel.changeSound { it.withClearVoice(on) } },
                modifier = Modifier.semantics { contentDescription = title },
            )
        }
    }
}

/** Only what the phone supports; nothing at all if it supports none. */
@Composable
private fun Effects(viewModel: LibraryViewModel) {
    val support by DeviceEffects.support.collectAsState()
    if (support.available.isEmpty()) return
    val sound = viewModel.sound
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(26.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            EffectKind.entries.filter { it in support.available }.forEach { kind ->
                val setting = when (kind) {
                    EffectKind.BASS -> sound.values.bass
                    EffectKind.VIRTUALIZER -> sound.values.virtualizer
                    EffectKind.LOUDNESS -> sound.values.loudness
                }
                val title = stringResource(
                    when (kind) {
                        EffectKind.BASS -> R.string.bass_boost
                        EffectKind.VIRTUALIZER -> R.string.virtualizer
                        EffectKind.LOUDNESS -> R.string.loudness_enhancer
                    },
                )
                fun change(next: EffectSetting) = viewModel.changeSound {
                    it.edited(
                        when (kind) {
                            EffectKind.BASS -> it.values.copy(bass = next)
                            EffectKind.VIRTUALIZER -> it.values.copy(virtualizer = next)
                            EffectKind.LOUDNESS -> it.values.copy(loudness = next)
                        },
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, fontSize = 17.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = setting.on,
                        enabled = sound.enabled,
                        onCheckedChange = { change(setting.copy(on = it)) },
                        modifier = Modifier.semantics { contentDescription = title },
                    )
                }
                if (kind in support.adjustable) {
                    val percent = stringResource(R.string.percent_value, setting.strength)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            IntSlider(
                                setting.strength,
                                0..100,
                                5,
                                title,
                                percent,
                                enabled = sound.enabled && setting.on,
                            ) { change(setting.copy(strength = it)) }
                        }
                        Text(percent, fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp))
                    }
                }
                if (kind == EffectKind.VIRTUALIZER) {
                    Text(
                        stringResource(R.string.virtualizer_hint),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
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
            IntSlider(value, range, step, title, shown, onChange = onChange)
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
    enabled: Boolean = true,
    onChange: (Int) -> Unit,
) {
    Slider(
        enabled = enabled,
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
