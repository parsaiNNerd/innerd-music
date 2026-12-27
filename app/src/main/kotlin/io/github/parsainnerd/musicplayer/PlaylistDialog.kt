package io.github.parsainnerd.musicplayer

import io.github.parsainnerd.musicplayer.core.Playlist
import io.github.parsainnerd.musicplayer.core.Song

/** The playlist dialog on screen. */
sealed interface PlaylistDialog {
    /** Choosing where [song] goes. */
    data class Pick(val song: Song, val playlists: List<Playlist>) : PlaylistDialog

    /** Naming a new playlist, which then receives [song] if there is one. */
    data class Create(val song: Song?) : PlaylistDialog
    data class Rename(val id: Long, val name: String) : PlaylistDialog
    data class Delete(val id: Long, val name: String) : PlaylistDialog
}
