package io.github.parsainnerd.musicplayer

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import io.github.parsainnerd.musicplayer.core.Song
import kotlin.math.abs

/** The display name of the file behind [uri], or empty. Call off the main thread. */
fun fileNameOf(context: Context, uri: Uri): String {
    if (uri.scheme == "file") return uri.lastPathSegment.orEmpty()
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            .orEmpty()
    } catch (error: Exception) {
        Log.w("Music", "No file name", error)
        ""
    }
}

/**
 * A song for a file another app handed over, or null when it cannot be read or holds
 * no audio. Such songs have negative ids. Call off the main thread.
 */
fun readExternal(context: Context, uri: Uri): Song? {
    try {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.close() ?: return null
    } catch (error: Exception) {
        Log.w("Music", "Could not open the file", error)
        return null
    }
    val name = fileNameOf(context, uri)
    var title = ""
    var artist = ""
    var album = ""
    var duration = 0L
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        if (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == null) return null
        title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty()
        artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
        album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
        duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (error: Exception) {
        // The player may still manage it, and reports it if not.
        Log.w("Music", "No tags", error)
    } finally {
        retriever.release()
    }
    return Song(
        id = -(abs(uri.toString().hashCode().toLong()) + 1),
        title = title.ifBlank { name.substringBeforeLast('.').ifBlank { uri.lastPathSegment.orEmpty() } },
        artist = artist,
        album = album,
        durationMs = duration,
        dateAdded = 0L,
        contentUri = uri.toString(),
        albumArtUri = uri.toString(),
        folderName = "",
        folderPath = "",
        fileName = name,
        track = 0u,
    )
}
