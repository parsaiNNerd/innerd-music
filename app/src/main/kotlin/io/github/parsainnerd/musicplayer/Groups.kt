package io.github.parsainnerd.musicplayer

/** The tabs under the title. */
enum class LibraryTab { TRACKS, ARTISTS, FOLDERS }

/** The artist or folder whose songs are open. */
sealed interface OpenGroup {
    data class Artist(val key: String, val name: String) : OpenGroup
    data class Folder(val path: String, val name: String) : OpenGroup
}
