package io.github.parsainnerd.musicplayer.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.parsainnerd.musicplayer.LibraryViewModel
import io.github.parsainnerd.musicplayer.R
import io.github.parsainnerd.musicplayer.SongLyrics
import io.github.parsainnerd.musicplayer.core.LyricLine
import io.github.parsainnerd.musicplayer.core.Song
import io.github.parsainnerd.musicplayer.lyricIndex
import io.github.parsainnerd.musicplayer.playback.NowPlaying

/** The lyrics of the playing song, with the seek bar and controls below. */
@Composable
internal fun ColumnScope.LyricsView(
    viewModel: LibraryViewModel,
    song: Song?,
    playing: NowPlaying,
    onClose: () -> Unit,
) {
    val loaded by produceState(song?.let(viewModel.lyrics::cached), song) {
        value = song?.let { viewModel.lyrics.load(it) }
    }
    // Never the previous song's lines while the next song loads.
    val current: SongLyrics? = loaded?.takeIf { it.song == song }
    val synced = current?.lyrics?.takeIf { it.synced }
    val times = remember(synced) { synced?.lines?.map { it.timeMs }?.toLongArray() ?: LongArray(0) }
    var position by remember(playing.mediaId) { mutableLongStateOf(0L) }
    // Changes only when another line starts, not with every position.
    val active = remember(times, playing.mediaId) { derivedStateOf { lyricIndex(times, position) } }

    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                playing.title,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                playing.artist,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    // A tap returns to the cover. Scrolling consumes the gesture, so it is not a tap.
    val close by rememberUpdatedState(onClose)
    Box(
        Modifier.fillMaxWidth().weight(1f).pointerInput(Unit) { detectTapGestures { close() } },
        Alignment.Center,
    ) {
        val lines = current?.lyrics?.lines
        when {
            // A song that is not in the library has no file to read.
            lines != null -> LyricsList(playing.mediaId, lines, synced != null, active)
            current != null || (song == null && !viewModel.loading) -> Text(
                stringResource(R.string.no_lyrics),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(32.dp),
            )
            else -> CircularProgressIndicator()
        }
    }
    SeekBar(
        viewModel.player,
        playing,
        onPosition = { position = it },
        nextMoment = { now -> times.getOrNull(lyricIndex(times, now) + 1) },
    )
    Controls(viewModel.player, playing)
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun LyricsList(mediaId: String, lines: List<LyricLine>, synced: Boolean, active: State<Int>) {
    val state = remember(mediaId, lines) { LazyListState() }
    if (synced) {
        LaunchedEffect(state) {
            snapshotFlow { active.value }.collect { index ->
                // Leaves the list alone while the reader is scrolling it.
                if (index >= 0 && !state.isScrollInProgress) {
                    val height = state.layoutInfo.viewportSize.height
                    state.animateScrollToItem(index, -height / 3)
                }
            }
        }
    }
    LazyColumn(
        state = state,
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 24.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(lines.size) { index ->
            LyricText(lines[index], synced, index, lines, active)
        }
    }
}

/** Lines sharing the current time, such as a translation, light up together. */
@Composable
private fun LyricText(line: LyricLine, synced: Boolean, index: Int, lines: List<LyricLine>, active: State<Int>) {
    val lit by remember(lines, index) {
        derivedStateOf { lines.getOrNull(active.value)?.timeMs == line.timeMs }
    }
    val highlighted = synced && lit
    val color = MaterialTheme.colorScheme.onBackground
    Text(
        // A timed blank line is an instrumental pause.
        line.text.ifEmpty { if (synced) "♪" else "" },
        color = if (synced && !highlighted) color.copy(alpha = 0.45f) else color,
        fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal,
        style = TextStyle(
            fontSize = 19.sp,
            lineHeight = 28.sp,
            textAlign = TextAlign.Center,
            textDirection = if (line.rtl) TextDirection.Rtl else TextDirection.Ltr,
        ),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    )
}
