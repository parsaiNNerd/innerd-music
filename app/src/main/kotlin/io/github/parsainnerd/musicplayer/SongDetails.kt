package io.github.parsainnerd.musicplayer

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import io.github.parsainnerd.musicplayer.core.Song

/** What the file itself says; null where unknown. */
data class SongDetails(val format: String?, val bitrate: Int?, val sampleRate: Int?, val size: Long?)

/** Reads the details of one song. Nothing is estimated. Call off the main thread. */
fun readDetails(context: Context, song: Song): SongDetails {
    val uri = Uri.parse(song.contentUri)
    var mime: String? = null
    var bitrate: Int? = null
    var sampleRate: Int? = null
    var size: Long? = null
    try {
        size = context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize.takeIf { n -> n > 0 } }
        mime = context.contentResolver.getType(uri)
    } catch (error: Exception) {
        Log.w("Music", "No file size", error)
    }
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()
    } catch (error: Exception) {
        Log.w("Music", "No bitrate", error)
    } finally {
        retriever.release()
    }
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(context, uri, null)
        for (track in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(track)
            if (format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") != true) continue
            if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            }
            if (bitrate == null && format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                bitrate = format.getInteger(MediaFormat.KEY_BIT_RATE)
            }
            break
        }
    } catch (error: Exception) {
        Log.w("Music", "No audio format", error)
    } finally {
        extractor.release()
    }
    val extension = song.fileName.substringAfterLast('.', "")
    val format = extension.ifBlank { mime?.substringAfterLast('/').orEmpty() }.uppercase(java.util.Locale.ROOT)
    return SongDetails(format.ifBlank { null }, bitrate?.takeIf { it > 0 }, sampleRate?.takeIf { it > 0 }, size)
}
