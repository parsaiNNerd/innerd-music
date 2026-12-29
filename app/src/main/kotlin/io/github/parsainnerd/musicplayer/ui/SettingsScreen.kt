package io.github.parsainnerd.musicplayer.ui

import io.github.parsainnerd.musicplayer.AppLanguage
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.parsainnerd.musicplayer.AppTheme
import io.github.parsainnerd.musicplayer.BuildConfig
import io.github.parsainnerd.musicplayer.LibraryTab
import io.github.parsainnerd.musicplayer.LibraryViewModel
import io.github.parsainnerd.musicplayer.R
import io.github.parsainnerd.musicplayer.core.SortOrder
import io.github.parsainnerd.musicplayer.playback.MAX_CROSSFADE_SECONDS
import io.github.parsainnerd.musicplayer.playback.MAX_REPLAY_SECONDS
import io.github.parsainnerd.musicplayer.visibleTabs

@Composable
internal fun SettingsScreen(viewModel: LibraryViewModel, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier.windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            ),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 20.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
                }
                Text(
                    stringResource(R.string.settings),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                Section(R.string.theme) {
                    AppTheme.entries.forEach { theme ->
                        val label = when (theme) {
                            AppTheme.SYSTEM -> R.string.theme_system
                            AppTheme.LIGHT -> R.string.theme_light
                            AppTheme.DARK -> R.string.theme_dark
                        }
                        Choice(label, theme == viewModel.theme) { viewModel.chooseTheme(theme) }
                    }
                }
                Section(R.string.language) {
                    AppLanguage.entries.forEach { language ->
                        val label = when (language) {
                            AppLanguage.SYSTEM -> R.string.theme_system
                            AppLanguage.ENGLISH -> R.string.language_english
                            AppLanguage.PERSIAN -> R.string.language_persian
                        }
                        Choice(label, language == viewModel.language) { viewModel.chooseLanguage(language) }
                    }
                }
                Section(R.string.shown_tabs) {
                    val visible = visibleTabs(viewModel.hiddenTabs)
                    LibraryTab.entries.forEach { tab ->
                        val label = when (tab) {
                            LibraryTab.TRACKS -> R.string.tracks
                            LibraryTab.ARTISTS -> R.string.artists
                            LibraryTab.FOLDERS -> R.string.folders
                            LibraryTab.PLAYLISTS -> R.string.playlists
                            LibraryTab.ALBUMS -> R.string.albums
                        }
                        val checked = tab in visible
                        // The last visible tab cannot be turned off.
                        Check(label, checked, enabled = !checked || visible.size > 1) {
                            viewModel.setTabShown(tab, it)
                        }
                    }
                }
                Section(R.string.default_sort) {
                    SortOrder.entries.forEach { order ->
                        Choice(sortLabel(order), order == viewModel.defaultSort) { viewModel.chooseDefaultSort(order) }
                    }
                }
                Section(R.string.previous_button) {
                    val seconds = viewModel.replaySeconds
                    val label = stringResource(R.string.replay_threshold)
                    val shown = stringResource(R.string.seconds_short, seconds)
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                        Row(Modifier.fillMaxWidth()) {
                            Text(label, fontSize = 17.sp, modifier = Modifier.weight(1f))
                            Text(shown, fontSize = 17.sp, color = MaterialTheme.colorScheme.primary)
                        }
                        IntSlider(
                            seconds,
                            0..MAX_REPLAY_SECONDS,
                            1,
                            label,
                            shown,
                            onChange = viewModel::chooseReplaySeconds,
                        )
                        Text(
                            if (seconds == 0) {
                                stringResource(R.string.replay_always)
                            } else {
                                stringResource(R.string.replay_explained, seconds)
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                        )
                    }
                }
                Section(R.string.crossfade) {
                    val seconds = viewModel.crossfadeSeconds
                    val label = stringResource(R.string.crossfade)
                    val shown = if (seconds == 0) {
                        stringResource(R.string.crossfade_off)
                    } else {
                        stringResource(R.string.seconds_short, seconds)
                    }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                        Row(Modifier.fillMaxWidth()) {
                            Text(label, fontSize = 17.sp, modifier = Modifier.weight(1f))
                            Text(shown, fontSize = 17.sp, color = MaterialTheme.colorScheme.primary)
                        }
                        IntSlider(
                            seconds,
                            0..MAX_CROSSFADE_SECONDS,
                            1,
                            label,
                            shown,
                            onChange = viewModel::chooseCrossfade,
                        )
                        Text(
                            stringResource(R.string.crossfade_explained),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                        )
                    }
                }
                Section(R.string.about) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                        Text(stringResource(R.string.title), fontSize = 17.sp)
                        val muted = MaterialTheme.colorScheme.onSurfaceVariant
                        Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), color = muted, fontSize = 13.sp)
                        Text(stringResource(R.string.about_line), color = muted, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.safeDrawing))
            }
        }
    }
}

/** A titled rounded card. */
@Composable
private fun Section(title: Int, content: @Composable ColumnScope.() -> Unit) {
    Text(
        stringResource(title),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 8.dp),
    )
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(26.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    ) {
        Column(Modifier.padding(vertical = 8.dp).selectableGroup(), content = content)
    }
}

@Composable
private fun Check(label: Int, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
            .heightIn(min = 52.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Spacer(Modifier.width(16.dp))
        Text(stringResource(label), fontSize = 17.sp)
    }
}

@Composable
private fun Choice(label: Int, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 52.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(16.dp))
        Text(stringResource(label), fontSize = 17.sp)
    }
}
