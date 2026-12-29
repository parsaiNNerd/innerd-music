package io.github.parsainnerd.musicplayer.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.parsainnerd.musicplayer.LibraryViewModel
import io.github.parsainnerd.musicplayer.R
import io.github.parsainnerd.musicplayer.playback.BuiltInPreset
import io.github.parsainnerd.musicplayer.playback.MAX_PRESET_NAME
import io.github.parsainnerd.musicplayer.playback.UserPreset
import io.github.parsainnerd.musicplayer.playback.cleanPresetName
import io.github.parsainnerd.musicplayer.playback.nameTaken
import io.github.parsainnerd.musicplayer.playback.twinOf

private enum class PresetAction { SAVE, OVERWRITE, RENAME, DELETE }

private fun presetLabel(preset: BuiltInPreset): Int = when (preset) {
    BuiltInPreset.FLAT -> R.string.preset_flat
    BuiltInPreset.BASS -> R.string.preset_bass
    BuiltInPreset.BASS_BOOST_PLUS -> R.string.preset_bass_plus
    BuiltInPreset.TREBLE -> R.string.preset_treble
    BuiltInPreset.VOCAL -> R.string.preset_vocal
    BuiltInPreset.ROCK -> R.string.preset_rock
    BuiltInPreset.POP -> R.string.preset_pop
    BuiltInPreset.JAZZ -> R.string.preset_jazz
    BuiltInPreset.CLASSICAL -> R.string.preset_classical
    BuiltInPreset.DANCE -> R.string.preset_dance
    BuiltInPreset.ELECTRONIC -> R.string.preset_electronic
    BuiltInPreset.HIP_HOP -> R.string.preset_hip_hop
    BuiltInPreset.ACOUSTIC -> R.string.preset_acoustic
    BuiltInPreset.LOUDNESS -> R.string.preset_loudness
    BuiltInPreset.CUSTOM -> R.string.preset_custom
}

/**
 * Built-in presets, saved presets and "Save", in one scrolling row. With the equalizer off
 * the presets are dimmed; saved ones can still be renamed or deleted by a long press.
 */
@Composable
internal fun PresetChips(viewModel: LibraryViewModel) {
    val sound = viewModel.sound
    var action by rememberSaveable { mutableStateOf<PresetAction?>(null) }
    var target by rememberSaveable { mutableStateOf(0L) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BuiltInPreset.entries.forEach { preset ->
            Chip(
                stringResource(presetLabel(preset)),
                selected = sound.selection == preset.name,
                dimmed = !sound.enabled,
                onClick = { if (sound.enabled) viewModel.changeSound { it.withBuiltIn(preset) } },
            )
        }
        viewModel.soundPresets.forEach { preset ->
            var menu by remember(preset.id) { mutableStateOf(false) }
            Box {
                Chip(
                    preset.name,
                    selected = sound.selection == preset.selection,
                    dimmed = !sound.enabled,
                    onClick = { if (sound.enabled) viewModel.changeSound { it.withUser(preset) } },
                    onLongClick = { menu = true },
                )
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    fun choose(chosen: PresetAction) {
                        menu = false
                        target = preset.id
                        action = chosen
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.overwrite)) },
                        onClick = { choose(PresetAction.OVERWRITE) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.rename)) },
                        onClick = { choose(PresetAction.RENAME) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete)) },
                        onClick = { choose(PresetAction.DELETE) },
                    )
                }
            }
        }
        Chip(stringResource(R.string.save_preset), selected = false, onClick = { action = PresetAction.SAVE })
    }

    val preset = viewModel.soundPresets.firstOrNull { it.id == target }
    val close = { action = null }
    when (action) {
        PresetAction.SAVE -> NameDialog(viewModel, null, close)
        PresetAction.RENAME -> if (preset != null) NameDialog(viewModel, preset, close)
        PresetAction.OVERWRITE -> if (preset != null) {
            val twin = twinOf(viewModel.soundPresets, sound.values, except = preset.id)
            Confirm(
                title = stringResource(R.string.overwrite_title, preset.name),
                body = twin?.let { stringResource(R.string.preset_twin, it.name) }
                    ?: stringResource(R.string.overwrite_body),
                confirm = R.string.overwrite,
                onDismiss = close,
            ) { viewModel.overwriteSoundPreset(preset.id) }
        }
        PresetAction.DELETE -> if (preset != null) {
            Confirm(
                title = stringResource(R.string.delete_preset),
                body = preset.name,
                confirm = R.string.delete,
                onDismiss = close,
            ) { viewModel.deleteSoundPreset(preset) }
        }
        null -> {}
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Chip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    dimmed: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val alpha = if (dimmed) 0.45f else 1f
    Surface(
        color = (if (selected) colors.primary else colors.surface).copy(alpha = alpha),
        contentColor = (if (selected) colors.onPrimary else colors.onSurface).copy(alpha = alpha),
        shape = CircleShape,
        modifier = Modifier
            .clip(CircleShape)
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
            .semantics { this.selected = selected },
    ) {
        Box(Modifier.heightIn(min = 40.dp).padding(horizontal = 16.dp), Alignment.Center) {
            Text(label, fontSize = 14.sp, maxLines = 1)
        }
    }
}

/** Names a new preset, or renames [renamed]. A preset that sounds the same is pointed out. */
@Composable
private fun NameDialog(viewModel: LibraryViewModel, renamed: UserPreset?, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(renamed?.name.orEmpty()) }
    val presets = viewModel.soundPresets
    val taken = nameTaken(presets, name, except = renamed?.id)
    val twin = if (renamed == null) twinOf(presets, viewModel.sound.values) else null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (renamed == null) R.string.save_preset else R.string.rename)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(MAX_PRESET_NAME) },
                    label = { Text(stringResource(R.string.playlist_name)) },
                    isError = taken,
                    singleLine = true,
                )
                if (taken) Text(stringResource(R.string.name_taken), color = MaterialTheme.colorScheme.error)
                if (twin != null) {
                    Text(stringResource(R.string.preset_twin, twin.name), color = MaterialTheme.colorScheme.primary)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = cleanPresetName(name).isNotEmpty() && !taken,
                onClick = {
                    if (renamed == null) {
                        viewModel.saveSoundPreset(name)
                    } else {
                        viewModel.renameSoundPreset(renamed.id, name)
                    }
                    onDismiss()
                },
            ) {
                Text(stringResource(if (twin != null) R.string.save_anyway else R.string.ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Confirm(title: String, body: String, confirm: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = {
                onConfirm()
                onDismiss()
            }) { Text(stringResource(confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
