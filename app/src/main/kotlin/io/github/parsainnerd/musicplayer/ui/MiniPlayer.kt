package io.github.parsainnerd.musicplayer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.parsainnerd.musicplayer.LibraryViewModel
import io.github.parsainnerd.musicplayer.R

/** Reads the playback state itself, so changes here never recompose the song list. */
@Composable
fun MiniPlayer(
    viewModel: LibraryViewModel,
    onOpen: () -> Unit,
    onQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val player = viewModel.player
    val playing = player.nowPlaying ?: return
    Surface(
        color = Color(0xFF0D2E28),
        contentColor = Color.White,
        shape = CircleShape,
        modifier = modifier.padding(horizontal = 8.dp, vertical = 6.dp).fillMaxWidth(),
    ) {
        Row(
            Modifier
                .clickable(onClickLabel = stringResource(R.string.now_playing), onClick = onOpen)
                .height(64.dp)
                .padding(start = 9.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(viewModel.songFor(playing.mediaId), viewModel.artwork, 46.dp, CircleShape)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(playing.title, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    playing.artist,
                    color = Color(0xFFA9C4BE),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            LeftToRight {
                Row {
                    Control(R.drawable.ic_previous, R.string.previous, playing.canPrevious, player::previous)
                    Control(
                        if (playing.showPlay) R.drawable.ic_play else R.drawable.ic_pause,
                        if (playing.showPlay) R.string.play else R.string.pause,
                        true,
                        player::playPause,
                    )
                    Control(R.drawable.ic_next, R.string.next, playing.canNext, player::next)
                }
            }
            Control(R.drawable.ic_queue, R.string.queue, true, onQueue)
        }
    }
}

@Composable
private fun Control(icon: Int, label: Int, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(44.dp)) {
        Icon(
            painterResource(icon),
            stringResource(label),
            tint = if (enabled) Color.White else Color.White.copy(alpha = 0.35f),
        )
    }
}
