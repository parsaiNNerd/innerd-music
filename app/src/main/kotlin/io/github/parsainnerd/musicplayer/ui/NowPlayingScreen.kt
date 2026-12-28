package io.github.parsainnerd.musicplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import io.github.parsainnerd.musicplayer.CoverArt
import io.github.parsainnerd.musicplayer.LibraryViewModel
import io.github.parsainnerd.musicplayer.R
import io.github.parsainnerd.musicplayer.core.Song
import io.github.parsainnerd.musicplayer.playback.NowPlaying
import io.github.parsainnerd.musicplayer.playback.PlayerConnection

/** Full-screen player over the list. Swipe down, the chevron or Back closes it. */
@Composable
fun NowPlayingScreen(viewModel: LibraryViewModel, onClose: () -> Unit) {
    val player = viewModel.player
    val playing = player.nowPlaying ?: return
    val song = viewModel.songFor(playing.mediaId)
    val art by produceState<CoverArt?>(null, song) {
        value = song?.let { viewModel.artwork.loadLarge(it) }
    }
    BackHandler(onBack = onClose)
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    // Registered after the close handler, so Back leaves the lyrics first.
    BackHandler(enabled = showLyrics) { showLyrics = false }
    var showEqualizer by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = showEqualizer) { showEqualizer = false }

    val dark = LocalDarkTheme.current
    val background = MaterialTheme.colorScheme.background
    val cover = art?.let { Color(it.color) } ?: MaterialTheme.colorScheme.surfaceVariant
    // Pulled toward the theme, so the text stays readable over any cover.
    val toward = if (dark) Color.Black else Color.White
    val top by animateColorAsState(lerp(cover, toward, if (dark) 0.35f else 0.45f), label = "top")
    val middle by animateColorAsState(lerp(cover, toward, if (dark) 0.72f else 0.75f), label = "middle")
    var dragged by remember { mutableFloatStateOf(0f) }

    Surface(
        color = background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = dragged }
            .pointerInput(showLyrics, showEqualizer) {
                // Dragging scrolls these views, so it does not close the player there.
                if (showLyrics || showEqualizer) return@pointerInput
                detectVerticalDragGestures(
                    onDragEnd = { if (dragged > size.height * 0.18f) onClose() else dragged = 0f },
                    onDragCancel = { dragged = 0f },
                ) { _, amount -> dragged = (dragged + amount).coerceAtLeast(0f) }
            },
    ) {
        Column(
            Modifier
                .background(Brush.verticalGradient(listOf(top, middle, background)))
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            if (showEqualizer) {
                EqualizerView(viewModel, onClose = { showEqualizer = false })
            } else if (showLyrics) {
                LyricsView(viewModel, song, playing, onClose = { showLyrics = false })
            } else {
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_chevron_down), stringResource(R.string.close_player))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SleepTimerButton(player)
                        IconButton(onClick = { showEqualizer = true }) {
                            Icon(painterResource(R.drawable.ic_equalizer), stringResource(R.string.equalizer))
                        }
                        IconButton(onClick = { showLyrics = true }) {
                            Icon(painterResource(R.drawable.ic_lyrics), stringResource(R.string.lyrics))
                        }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    if (maxWidth > maxHeight) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LargeCover(art, { showLyrics = true }, Modifier.weight(1f).padding(16.dp))
                            Column(Modifier.weight(1f)) { Details(viewModel, song, playing) }
                        }
                    } else {
                        Column {
                            LargeCover(
                                art,
                                { showLyrics = true },
                                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp),
                            )
                            Details(viewModel, song, playing)
                            Spacer(Modifier.height(24.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LargeCover(art: CoverArt?, onTap: () -> Unit, modifier: Modifier) {
    val image = remember(art) { art?.bitmap?.asImageBitmap() }
    Box(modifier, Alignment.Center) {
        Box(
            Modifier
                .aspectRatio(1f)
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                // A drag past the touch slop cancels the tap, so swipe-down still closes.
                .clickable(onClickLabel = stringResource(R.string.show_lyrics), role = Role.Button, onClick = onTap),
            Alignment.Center,
        ) {
            if (image == null) {
                Icon(
                    painterResource(R.drawable.ic_note),
                    null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(96.dp),
                )
            } else {
                Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            // A small mark that the cover can be tapped for lyrics.
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(14.dp)
                    .size(32.dp)
                    .background(Color.Black.copy(alpha = 0.4f), CircleShape),
                Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_lyrics),
                    null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun Details(viewModel: LibraryViewModel, song: Song?, playing: NowPlaying) {
    val player = viewModel.player
    Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) {
        // Padded on both sides, so the text stays centred beside the heart.
        Column(Modifier.fillMaxWidth().padding(horizontal = 36.dp)) { TitleAndArtist(playing) }
        // A song no longer in the library cannot be saved.
        if (song != null && song.id >= 0) {
            val favorite = song.id in viewModel.favoriteIds
            IconButton(
                onClick = { viewModel.setFavorite(song, !favorite) },
                modifier = Modifier.padding(end = 12.dp),
            ) {
                Icon(
                    painterResource(if (favorite) R.drawable.ic_heart else R.drawable.ic_heart_outline),
                    stringResource(if (favorite) R.string.remove_favorite else R.string.add_favorite),
                    tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                )
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    SeekBar(player, playing)
    Spacer(Modifier.height(8.dp))
    Controls(player, playing)
}

@Composable
private fun TitleAndArtist(playing: NowPlaying) {
    Text(
        playing.title,
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
    )
    Text(
        playing.artist,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 15.sp,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 4.dp),
    )
}

@Composable
internal fun Controls(player: PlayerConnection, playing: NowPlaying) = LeftToRight {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Toggle(
            R.drawable.ic_shuffle,
            if (playing.shuffle) R.string.shuffle_on else R.string.shuffle_off,
            active = playing.shuffle,
            onClick = player::toggleShuffle,
        )
        Transport(R.drawable.ic_previous, R.string.previous, playing.canPrevious, player::previous)
        IconButton(
            onClick = player::playPause,
            modifier = Modifier.size(72.dp).background(MaterialTheme.colorScheme.onBackground, CircleShape),
        ) {
            Icon(
                painterResource(if (playing.showPlay) R.drawable.ic_play else R.drawable.ic_pause),
                stringResource(if (playing.showPlay) R.string.play else R.string.pause),
                tint = MaterialTheme.colorScheme.background,
                modifier = Modifier.size(36.dp),
            )
        }
        Transport(R.drawable.ic_next, R.string.next, playing.canNext, player::next)
        Toggle(
            if (playing.repeatMode == Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
            when (playing.repeatMode) {
                Player.REPEAT_MODE_ONE -> R.string.repeat_one
                Player.REPEAT_MODE_ALL -> R.string.repeat_all
                else -> R.string.repeat_off
            },
            active = playing.repeatMode != Player.REPEAT_MODE_OFF,
            onClick = player::cycleRepeat,
        )
    }
}

@Composable
private fun Transport(icon: Int, label: Int, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(56.dp)) {
        Icon(painterResource(icon), stringResource(label), modifier = Modifier.size(36.dp))
    }
}

/** Active is shown by the accent colour and a dot under the icon; off is dimmed. */
@Composable
private fun Toggle(icon: Int, label: Int, active: Boolean, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Box(Modifier.size(48.dp), Alignment.Center) {
            Icon(
                painterResource(icon),
                stringResource(label),
                tint = if (active) accent else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
            )
            if (active) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 4.dp)
                        .size(5.dp)
                        .background(accent, CircleShape),
                )
            }
        }
    }
}
