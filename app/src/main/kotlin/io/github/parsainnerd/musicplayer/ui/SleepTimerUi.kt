package io.github.parsainnerd.musicplayer.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.parsainnerd.musicplayer.R
import io.github.parsainnerd.musicplayer.playback.PlayerConnection
import io.github.parsainnerd.musicplayer.playback.SLEEP_END_OF_SONG
import io.github.parsainnerd.musicplayer.playback.SLEEP_OFF
import io.github.parsainnerd.musicplayer.playback.SleepState
import kotlinx.coroutines.delay

private val choices = listOf(SLEEP_OFF, 5, 10, 15, 30, 45, 60, SLEEP_END_OF_SONG)

/** The moon button, with the time left beside it while the timer runs. */
@Composable
internal fun SleepTimerButton(player: PlayerConnection) {
    var open by rememberSaveable { mutableStateOf(false) }
    val state = player.sleep
    val left = remaining(state)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (left != null) {
            Text(left, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
        }
        IconButton(onClick = { open = true }) {
            Icon(
                painterResource(R.drawable.ic_moon),
                stringResource(R.string.sleep_timer),
                tint = if (state.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
            )
        }
    }
    if (open) {
        SleepDialog(state, left, onChoose = {
            player.setSleepTimer(it)
            open = false
        }, onDismiss = { open = false })
    }
}

/** Null when off. Wakes only when the shown minute changes. */
@Composable
private fun remaining(state: SleepState): String? {
    if (!state.active) return null
    if (state.endOfSong) return stringResource(R.string.sleep_end_short)
    // Keyed, so a changed timer never shows the old number.
    val minutes = key(state) {
        val shown by produceState(state.minutesLeft(SystemClock.elapsedRealtime())) {
            while (true) {
                val now = SystemClock.elapsedRealtime()
                value = state.minutesLeft(now)
                if (value == 0L) break
                delay(state.deadline - now - (value - 1) * 60_000L)
            }
        }
        shown
    }
    return stringResource(R.string.minutes_short, minutes.toInt())
}

@Composable
private fun SleepDialog(state: SleepState, left: String?, onChoose: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.sleep_timer)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                if (left != null && !state.endOfSong) {
                    Text(stringResource(R.string.sleep_remaining, left), color = MaterialTheme.colorScheme.primary)
                }
                choices.forEach { choice ->
                    val selected = choice == state.choice
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = selected, role = Role.RadioButton, onClick = { onChoose(choice) })
                            .heightIn(min = 48.dp)
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Text(
                            when (choice) {
                                SLEEP_OFF -> stringResource(R.string.sleep_off)
                                SLEEP_END_OF_SONG -> stringResource(R.string.sleep_end_of_song)
                                else -> stringResource(R.string.minutes_short, choice)
                            },
                        )
                    }
                }
            }
        },
    )
}
