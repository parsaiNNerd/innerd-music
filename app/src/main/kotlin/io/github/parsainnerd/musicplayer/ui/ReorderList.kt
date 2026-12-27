package io.github.parsainnerd.musicplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.parsainnerd.musicplayer.LibraryViewModel
import io.github.parsainnerd.musicplayer.R
import io.github.parsainnerd.musicplayer.core.Song

/** A user playlist, whose songs are dragged by their handle after a long press. */
@Composable
internal fun ReorderList(
    viewModel: LibraryViewModel,
    playlist: Long,
    songs: List<Song>,
    bottom: PaddingValues,
    onDetails: (Song) -> Unit,
) {
    var order by remember(songs) { mutableStateOf(songs) }
    var dragged by remember { mutableStateOf<Long?>(null) }
    // How far the dragged row is drawn from its place in the list.
    var offset by remember { mutableFloatStateOf(0f) }
    var scrollSpeed by remember { mutableFloatStateOf(0f) }
    val state = viewModel.groupListState

    fun move(from: Int, to: Int) {
        if (from !in order.indices || to !in order.indices) return
        // Keeps the list still when its first visible row changes places.
        val first = state.firstVisibleItemIndex
        if (from == first || to == first) state.requestScrollToItem(first, state.firstVisibleItemScrollOffset)
        order = order.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** Swaps with the neighbour once the dragged row's middle passes into it. */
    fun settle() {
        val rows = state.layoutInfo.visibleItemsInfo
        val row = rows.firstOrNull { it.key == dragged } ?: return
        val middle = row.offset + row.size / 2 + offset
        val target = rows.firstOrNull {
            it.key != dragged && middle >= it.offset && middle < it.offset + it.size
        } ?: return
        offset += (row.offset - target.offset).toFloat()
        move(row.index, target.index)
    }

    fun edge() {
        val info = state.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.key == dragged } ?: return
        val top = row.offset + offset
        val end = info.viewportEndOffset - info.afterContentPadding
        scrollSpeed = when {
            top < info.viewportStartOffset -> -row.size / 8f
            top + row.size > end -> row.size / 8f
            else -> 0f
        }
    }

    fun finish() {
        dragged = null
        offset = 0f
        scrollSpeed = 0f
        if (order != songs) viewModel.reorder(playlist, order)
    }

    // Runs only during a drag, one step per frame.
    LaunchedEffect(dragged) {
        while (dragged != null) {
            withFrameNanos {}
            if (scrollSpeed != 0f) {
                offset += state.scrollBy(scrollSpeed)
                settle()
            }
        }
    }

    LazyColumn(state = state, contentPadding = bottom, modifier = Modifier.fillMaxSize()) {
        items(order, key = { it.id }, contentType = { "song" }) { song ->
            val active = dragged == song.id
            Box(
                (if (active) Modifier else Modifier.animateItem())
                    .zIndex(if (active) 1f else 0f)
                    .graphicsLayer { translationY = if (active) offset else 0f }
                    .background(
                        if (active) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.background,
                    ),
            ) {
                SongRow(song, viewModel, { viewModel.playFromGroup(it) }, onDetails, playlist) {
                    val start by rememberUpdatedState {
                        dragged = song.id
                        offset = 0f
                    }
                    val drag by rememberUpdatedState { amount: Float ->
                        offset += amount
                        settle()
                        edge()
                    }
                    val end by rememberUpdatedState { finish() }
                    val label = stringResource(R.string.drag_to_reorder)
                    val up = stringResource(R.string.move_up)
                    val down = stringResource(R.string.move_down)
                    fun step(by: Int): Boolean {
                        val from = order.indexOf(song)
                        if (from + by !in order.indices) return false
                        move(from, from + by)
                        viewModel.reorder(playlist, order)
                        return true
                    }
                    Box(
                        Modifier
                            .size(44.dp)
                            .semantics {
                                contentDescription = label
                                customActions = listOf(
                                    CustomAccessibilityAction(up) { step(-1) },
                                    CustomAccessibilityAction(down) { step(1) },
                                )
                            }
                            .pointerInput(song.id) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { start() },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        drag(amount.y)
                                    },
                                    onDragEnd = { end() },
                                    onDragCancel = { end() },
                                )
                            },
                        Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_handle),
                            null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
