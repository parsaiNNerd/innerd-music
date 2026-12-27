package io.github.parsainnerd.musicplayer.playback

/**
 * The shuffled play order after an item was inserted at [insertAt]. [order] lists the
 * old item indices as they play. With [next] the new item plays after [current],
 * otherwise last. Pure function.
 */
fun insertIntoOrder(order: List<Int>, current: Int, insertAt: Int, next: Boolean): IntArray {
    val moved = order.map { if (it >= insertAt) it + 1 else it }.toMutableList()
    val playing = if (current >= insertAt) current + 1 else current
    moved.add(if (next) moved.indexOf(playing) + 1 else moved.size, insertAt)
    return moved.toIntArray()
}
