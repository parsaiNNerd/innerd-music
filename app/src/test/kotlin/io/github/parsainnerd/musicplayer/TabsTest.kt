package io.github.parsainnerd.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class TabsTest {
    @Test
    fun hidesAndShowsKeepingTheOrder() {
        var hidden = withTabShown(emptySet(), LibraryTab.ARTISTS, false)
        assertEquals(
            listOf(LibraryTab.TRACKS, LibraryTab.FOLDERS, LibraryTab.PLAYLISTS, LibraryTab.ALBUMS),
            visibleTabs(hidden),
        )
        hidden = withTabShown(hidden, LibraryTab.ARTISTS, true)
        assertEquals(LibraryTab.entries.toList(), visibleTabs(hidden))
    }

    @Test
    fun theLastTabStays() {
        var hidden = emptySet<String>()
        LibraryTab.entries.forEach { hidden = withTabShown(hidden, it, false) }
        assertEquals(listOf(LibraryTab.ALBUMS), visibleTabs(hidden))
        // Damaged settings that hide everything still leave a tab.
        assertEquals(listOf(LibraryTab.TRACKS), visibleTabs(LibraryTab.entries.map { it.name }.toSet()))
    }

    @Test
    fun aHiddenCurrentTabGivesWayToAVisibleOne() {
        val visible = visibleTabs(setOf("TRACKS", "ARTISTS"))
        assertEquals(LibraryTab.FOLDERS, tabToShow(LibraryTab.TRACKS, visible))
        assertEquals(LibraryTab.ALBUMS, tabToShow(LibraryTab.ALBUMS, visible))
    }
}
