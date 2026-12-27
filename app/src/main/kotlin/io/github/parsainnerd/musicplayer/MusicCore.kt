package io.github.parsainnerd.musicplayer

import android.content.Context
import io.github.parsainnerd.musicplayer.core.SongLibrary
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The one Rust library of the process. The screen and the playback service share it,
 * so there is only one writer of each file.
 */
object MusicCore {
    /** Grows when a play was recorded. */
    val history = MutableStateFlow(0)

    private var library: SongLibrary? = null

    /** Reads files the first time: not for the main thread. */
    @Synchronized
    fun library(context: Context): SongLibrary = library ?: SongLibrary().also {
        // Stays on this phone: this directory is never part of a cloud backup.
        val directory = context.applicationContext.noBackupFilesDir
        it.openStore(File(directory, "collections.txt").path)
        it.openHistory(File(directory, "history.txt").path)
        library = it
    }
}
