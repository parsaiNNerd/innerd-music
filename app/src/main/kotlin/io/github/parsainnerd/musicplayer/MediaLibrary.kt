package io.github.parsainnerd.musicplayer

import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import io.github.parsainnerd.musicplayer.core.Song
import io.github.parsainnerd.musicplayer.core.SortOrder
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

private const val FIRST_CHUNK = 200

/**
 * Reads all music from MediaStore (every indexed volume, including SD cards).
 * [onFirstChunk] receives the first rows early so the list can appear at once.
 * [rootFolderName] names songs lying directly on the main storage.
 */
suspend fun readSongs(
    resolver: ContentResolver,
    sort: SortOrder,
    rootFolderName: String,
    onFirstChunk: suspend (List<Song>) -> Unit,
): List<Song> {
    val media = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val albumArt = Uri.parse("content://media/external/audio/albumart")
    val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.ALBUM_ID,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.DATE_ADDED,
        MediaStore.Audio.Media.DISPLAY_NAME,
        MediaStore.Audio.Media.TRACK,
        // Android 9 and older only have the file path.
        if (Build.VERSION.SDK_INT >= 29) MediaStore.Audio.Media.RELATIVE_PATH else MediaStore.Audio.Media.DATA,
    ) + if (Build.VERSION.SDK_INT >= 29) arrayOf(MediaStore.Audio.Media.VOLUME_NAME) else emptyArray()
    val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0" +
        " AND ${MediaStore.Audio.Media.IS_RINGTONE} = 0" +
        " AND ${MediaStore.Audio.Media.IS_NOTIFICATION} = 0" +
        " AND ${MediaStore.Audio.Media.IS_ALARM} = 0"
    // Close to the Rust order, so the first chunk barely moves once sorting is done.
    val order = when (sort) {
        SortOrder.TITLE -> "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        SortOrder.ARTIST -> "${MediaStore.Audio.Media.ARTIST} COLLATE NOCASE ASC"
        SortOrder.DATE_ADDED -> "${MediaStore.Audio.Media.DATE_ADDED} DESC"
        SortOrder.DURATION -> "${MediaStore.Audio.Media.DURATION} ASC"
    }

    return resolver.query(media, projection, selection, null, order)?.use { cursor ->
        val songs = ArrayList<Song>(cursor.count)
        while (cursor.moveToNext()) {
            coroutineContext.ensureActive()
            val id = cursor.getLong(0)
            val artist = cursor.getString(2).orEmpty()
            val folder = if (Build.VERSION.SDK_INT >= 29) {
                folderOf(cursor.getString(10), cursor.getString(9), rootFolderName)
            } else {
                folderOfFile(cursor.getString(9), rootFolderName)
            }
            songs += Song(
                id = id,
                title = cursor.getString(1).orEmpty(),
                artist = if (artist == MediaStore.UNKNOWN_STRING) "" else artist,
                album = cursor.getString(3).orEmpty(),
                durationMs = cursor.getLong(5),
                dateAdded = cursor.getLong(6),
                contentUri = ContentUris.withAppendedId(media, id).toString(),
                albumArtUri = ContentUris.withAppendedId(albumArt, cursor.getLong(4)).toString(),
                folderName = folder.name,
                folderPath = folder.path,
                fileName = cursor.getString(7).orEmpty(),
                track = cursor.getInt(8).coerceAtLeast(0).toUInt(),
            )
            if (songs.size == FIRST_CHUNK && cursor.count > FIRST_CHUNK) onFirstChunk(songs.toList())
        }
        songs
    } ?: emptyList()
}
