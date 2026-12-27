package io.github.parsainnerd.musicplayer

import android.media.MediaMetadataRetriever
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import io.github.parsainnerd.musicplayer.core.Song
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val DISK_LIMIT_BYTES = 20L * 1024 * 1024
private const val TRIM_EVERY = 200
private const val COLOR_SAMPLE = 32

/** The large cover of the now-playing screen and its main colour. */
class CoverArt(val bitmap: Bitmap, val color: Int)

/** Cover thumbnails with a size-limited memory cache and disk cache, plus the large cover. */
class ArtworkLoader(private val context: Context) {
    private val resolver = context.contentResolver
    private val directory = File(context.cacheDir, "artwork")
    private val pixels = (56 * context.resources.displayMetrics.density).toInt().coerceAtMost(192)
    private val largePixels = context.resources.displayMetrics.run { minOf(widthPixels, heightPixels) }
        .coerceAtMost(1080)
    private val dispatcher = Dispatchers.IO.limitedParallelism(4)
    private val colors = ConcurrentHashMap<String, Int>()
    private val writes = AtomicInteger()
    private val missing: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val memory = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 16).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun cached(song: Song): Bitmap? = memory.get(key(song))

    suspend fun load(song: Song): Bitmap? {
        val key = key(song)
        memory.get(key)?.let { return it }
        if (key in missing) return null
        return withContext(dispatcher) {
            val file = File(directory, "$key.jpg")
            // Files from other apps are kept in memory only; their content may change.
            val bitmap = if (song.id < 0) {
                decode(song, pixels)
            } else {
                readDisk(file) ?: decode(song, pixels)?.also { writeDisk(file, it) }
            }
            if (bitmap == null) missing += key else memory.put(key, bitmap)
            bitmap
        }
    }

    /**
     * The large cover, for the now-playing screen only. It is not kept in a cache;
     * the colour is remembered per album.
     */
    suspend fun loadLarge(song: Song): CoverArt? {
        val bitmap = withContext(dispatcher) { decode(song, largePixels) } ?: return null
        val color = colors[song.albumArtUri] ?: withContext(Dispatchers.Default) {
            val sample = Bitmap.createScaledBitmap(bitmap, COLOR_SAMPLE, COLOR_SAMPLE, true)
            val values = IntArray(COLOR_SAMPLE * COLOR_SAMPLE)
            sample.getPixels(values, 0, COLOR_SAMPLE, 0, 0, COLOR_SAMPLE, COLOR_SAMPLE)
            coverColor(values)
        }.also { colors[song.albumArtUri] = it }
        return CoverArt(bitmap, color)
    }

    // MediaStore can reuse ids after a rescan; the date keeps old covers from matching.
    private fun key(song: Song) = "${song.id}-${song.dateAdded}"

    private fun readDisk(file: File): Bitmap? {
        if (!file.exists()) return null
        file.setLastModified(System.currentTimeMillis())
        return BitmapFactory.decodeFile(file.path)
    }

    private fun decode(song: Song, size: Int): Bitmap? = try {
        if (song.id < 0) {
            decodeEmbedded(Uri.parse(song.contentUri), size)
        } else if (Build.VERSION.SDK_INT >= 29) {
            shrink(resolver.loadThumbnail(Uri.parse(song.contentUri), Size(size, size), null), size)
        } else {
            decodeAlbumArt(Uri.parse(song.albumArtUri), size)
        }
    } catch (_: IOException) {
        null // No cover: the placeholder stays.
    } catch (_: RuntimeException) {
        null // Damaged or unreadable picture.
    }

    private fun decodeEmbedded(uri: Uri, size: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val data = retriever.embeddedPicture ?: return null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, options)
            var sample = 1
            while (minOf(options.outWidth, options.outHeight) / (sample * 2) >= size) sample *= 2
            options.inJustDecodeBounds = false
            options.inSampleSize = sample
            return BitmapFactory.decodeByteArray(data, 0, data.size, options)?.let { shrink(it, size) }
        } finally {
            retriever.release()
        }
    }

    private fun decodeAlbumArt(uri: Uri, size: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        var sample = 1
        while (minOf(options.outWidth, options.outHeight) / (sample * 2) >= size) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }?.let { shrink(it, size) }
    }

    private fun shrink(source: Bitmap, size: Int): Bitmap {
        val longest = maxOf(source.width, source.height)
        if (longest <= size) return source
        val width = (source.width * size / longest).coerceAtLeast(1)
        val height = (source.height * size / longest).coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }

    private fun writeDisk(file: File, bitmap: Bitmap) {
        try {
            directory.mkdirs()
            val temporary = File.createTempFile("art", ".tmp", directory)
            temporary.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            if (!temporary.renameTo(file)) temporary.delete()
            if (writes.getAndIncrement() % TRIM_EVERY == 0) trim()
        } catch (_: IOException) {
            // The disk cache is optional.
        }
    }

    private fun trim() {
        val files = directory.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        for (file in files) {
            total += file.length()
            if (total > DISK_LIMIT_BYTES) file.delete()
        }
    }
}
