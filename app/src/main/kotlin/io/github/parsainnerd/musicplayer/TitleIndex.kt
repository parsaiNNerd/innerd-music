package io.github.parsainnerd.musicplayer

private const val LATIN = "#ABCDEFGHIJKLMNOPQRSTUVWXYZ"
private const val PERSIAN = "\u0627"
private const val PERSIAN_RANK = 28

/** One entry of the index beside the list, and the row it jumps to. */
data class IndexEntry(val label: String, val position: Int)

/**
 * The index for [titles], which are sorted by title as the Rust core sorts them:
 * digits and symbols, Latin letters, then Persian. A letter without songs jumps to
 * the next letter that has some. Pure function.
 */
fun titleIndex(titles: List<String>): List<IndexEntry> {
    if (titles.isEmpty()) return emptyList()
    val first = IntArray(PERSIAN_RANK + 1) { -1 }
    titles.forEachIndexed { position, title ->
        val rank = titleRank(title)
        if (rank <= PERSIAN_RANK && first[rank] < 0) first[rank] = position
    }
    val entries = ArrayList<IndexEntry>(LATIN.length + 1)
    var next = titles.lastIndex
    if (first[PERSIAN_RANK] >= 0) {
        next = first[PERSIAN_RANK]
        entries += IndexEntry(PERSIAN, next)
    }
    for (rank in LATIN.indices.reversed()) {
        if (first[rank] >= 0) next = first[rank]
        entries += IndexEntry(LATIN[rank].toString(), next)
    }
    entries.reverse()
    return entries
}

/** 0 for digits and symbols, 1..26 for a..z, 28 for Persian and Arabic. */
private fun titleRank(title: String): Int {
    val start = title.firstOrNull { !it.isWhitespace() && !isIgnored(it) } ?: return 0
    return when (val c = start.lowercaseChar()) {
        in 'a'..'z' -> c - 'a' + 1
        in '\u06F0'..'\u06F9', in '\u0660'..'\u0669' -> 0
        in '\u0600'..'\u06FF' -> PERSIAN_RANK
        else -> when {
            c < 'a' -> 0
            c < '\u0600' -> PERSIAN_RANK - 1
            else -> PERSIAN_RANK + 1
        }
    }
}

// The same marks the Rust core skips when it sorts.
private fun isIgnored(c: Char) = c in '\u0300'..'\u036F' || c in '\u0610'..'\u061A' ||
    c in '\u064B'..'\u065F' || c == '\u0670' || c in '\u06D6'..'\u06DC' || c in '\u06DF'..'\u06E4' ||
    c in '\u06E7'..'\u06E8' || c in '\u06EA'..'\u06ED' || c == '\u0640' || c in '\u200B'..'\u200F' ||
    c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069' || c == '\uFEFF'
