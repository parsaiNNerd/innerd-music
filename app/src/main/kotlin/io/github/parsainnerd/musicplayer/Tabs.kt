package io.github.parsainnerd.musicplayer

/** The tabs under the title. */
enum class LibraryTab { TRACKS, ARTISTS, FOLDERS, PLAYLISTS, ALBUMS }

/** The tabs not in [hidden] (by name), in their order. Never empty. Pure function. */
fun visibleTabs(hidden: Set<String>): List<LibraryTab> =
    LibraryTab.entries.filter { it.name !in hidden }.ifEmpty { listOf(LibraryTab.TRACKS) }

/** [hidden] after showing or hiding [tab]; hiding the last visible tab changes nothing. */
fun withTabShown(hidden: Set<String>, tab: LibraryTab, shown: Boolean): Set<String> = when {
    shown -> hidden - tab.name
    visibleTabs(hidden) == listOf(tab) -> hidden
    else -> hidden + tab.name
}

/** [current] if it is still visible, else the first visible tab. */
fun tabToShow(current: LibraryTab, visible: List<LibraryTab>): LibraryTab =
    if (current in visible) current else visible.first()
