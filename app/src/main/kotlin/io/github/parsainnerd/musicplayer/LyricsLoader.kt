package io.github.parsainnerd.musicplayer

import android.content.Context
import android.net.Uri
import android.util.Log
import io.github.parsainnerd.musicplayer.core.Lyrics
import io.github.parsainnerd.musicplayer.core.Song
import io.github.parsainnerd.musicplayer.core.readLyrics
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The lyrics of one song; [lyrics] is null when its file has none. */
class SongLyrics(val song: Song, val lyrics: Lyrics?)

/** Reads embedded lyrics when asked, and remembers only the last song's. */
class LyricsLoader(context: Context) {
    private val resolver = context.contentResolver

    @Volatile
    private var last: SongLyrics? = null

    fun cached(song: Song): SongLyrics? = last?.takeIf { it.song == song }

    suspend fun load(song: Song): SongLyrics = cached(song) ?: withContext(Dispatchers.IO) {
        // Android opens the file; Rust reads just the tags through the descriptor.
        val lyrics = try {
            resolver.openFileDescriptor(Uri.parse(song.contentUri), "r")?.use { readLyrics(it.fd) }
        } catch (error: IOException) {
            Log.w("Music", "Could not open the song for its lyrics", error)
            null
        } catch (error: RuntimeException) {
            Log.w("Music", "Could not read lyrics", error)
            null
        }
        SongLyrics(song, lyrics).also { last = it }
    }
}

/** The line being sung at [positionMs], or -1 before the first. Pure function. */
fun lyricIndex(times: LongArray, positionMs: Long): Int {
    var low = 0
    var high = times.size
    while (low < high) {
        val middle = (low + high) ushr 1
        if (times[middle] <= positionMs) low = middle + 1 else high = middle
    }
    return low - 1
}
