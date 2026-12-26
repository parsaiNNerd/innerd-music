package io.github.parsainnerd.musicplayer.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.parsainnerd.musicplayer.IndexEntry
import io.github.parsainnerd.musicplayer.core.Song
import io.github.parsainnerd.musicplayer.titleIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val INDEX_WIDTH = 20.dp

/** The A–Z strip on the right of the title-sorted list. Tap or slide to jump. */
@Composable
internal fun AlphabetIndex(songs: List<Song>, onJump: (Int) -> Unit, modifier: Modifier = Modifier) {
    val entries by produceState(emptyList<IndexEntry>(), songs) {
        value = withContext(Dispatchers.Default) { titleIndex(songs.map { it.title }) }
    }
    val current by rememberUpdatedState(entries)
    val jump by rememberUpdatedState(onJump)
    BoxWithConstraints(modifier.width(INDEX_WIDTH).fillMaxHeight()) {
        if (entries.isEmpty()) return@BoxWithConstraints
        // Sized from the height, so every letter also fits on a short screen.
        val size = with(LocalDensity.current) { (maxHeight / entries.size * 0.75f).coerceAtMost(11.dp).toSp() }
        Column(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        var last = -1
                        fun select(y: Float) {
                            val list = current
                            if (list.isEmpty()) return
                            val index = (y / this@pointerInput.size.height * list.size).toInt()
                                .coerceIn(0, list.lastIndex)
                            if (index != last) {
                                last = index
                                jump(list[index].position)
                            }
                        }
                        val down = awaitFirstDown()
                        down.consume()
                        select(down.position.y)
                        drag(down.id) {
                            it.consume()
                            select(it.position.y)
                        }
                    }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            entries.forEach { entry ->
                Text(
                    entry.label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = size,
                    lineHeight = size,
                    modifier = Modifier.weight(1f).semantics {
                        onClick {
                            jump(entry.position)
                            true
                        }
                    },
                )
            }
        }
    }
}
