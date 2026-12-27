package io.github.parsainnerd.musicplayer

/** The tabs under the title. */
enum class LibraryTab { TRACKS, ARTISTS, FOLDERS, PLAYLISTS }

/** The id the Rust core gives the favorites list. */
const val FAVORITES_ID = 0L

/** The artist, folder or playlist whose songs are open. */
sealed interface OpenGroup {
    data class Artist(val key: String, val name: String) : OpenGroup
    data class Folder(val path: String, val name: String) : OpenGroup
    /** [name] is empty for favorites. */
    data class Playlist(val id: Long, val name: String) : OpenGroup
}
