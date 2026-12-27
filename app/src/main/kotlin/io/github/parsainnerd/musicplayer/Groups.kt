package io.github.parsainnerd.musicplayer

/** The tabs under the title. */
enum class LibraryTab { TRACKS, ARTISTS, FOLDERS, PLAYLISTS, ALBUMS }

/** The id the Rust core gives the favorites list. */
const val FAVORITES_ID = 0L

/** The ids of the recently played and most played lists. */
const val RECENT_ID = -1L
const val MOST_ID = -2L

/** The artist, folder, playlist or album whose songs are open. */
sealed interface OpenGroup {
    data class Artist(val key: String, val name: String) : OpenGroup
    data class Folder(val path: String, val name: String) : OpenGroup
    /** [name] is empty for songs without an album. */
    data class Album(val key: String, val name: String, val artist: String) : OpenGroup
    /** [name] is empty for favorites and the smart lists. */
    data class Playlist(val id: Long, val name: String) : OpenGroup
}
