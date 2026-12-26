package io.github.parsainnerd.musicplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.parsainnerd.musicplayer.R
import io.github.parsainnerd.musicplayer.playback.PlayerConnection

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(player: PlayerConnection, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Text(
            stringResource(R.string.queue),
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 24.dp, bottom = 8.dp),
        )
        val queue = player.queue
        val current = player.currentIndex
        // Opens at the playing song.
        val state = rememberLazyListState(initialFirstVisibleItemIndex = current)
        LazyColumn(state = state) {
            items(count = queue.size, key = { it }, contentType = { "queued" }) { index ->
                val entry = queue[index]
                val playing = index == current
                val accent = MaterialTheme.colorScheme.primary
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(if (playing) accent.copy(alpha = 0.16f) else Color.Transparent)
                        .semantics { selected = playing }
                        .clickable { player.jumpTo(index) }
                        .padding(horizontal = 24.dp, vertical = 10.dp),
                ) {
                    Text(
                        entry.title,
                        color = if (playing) accent else MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        entry.artist,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
