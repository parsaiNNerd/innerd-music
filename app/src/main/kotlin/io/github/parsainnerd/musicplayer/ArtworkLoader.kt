package io.github.parsainnerd.musicplayer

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

/** Cover thumbnails with a size-limited memory cache and disk cache. */
class ArtworkLoader(context: Context) {
    private val resolver = context.contentResolver
    private val directory = File(context.cacheDir, "artwork")
    private val pixels = (56 * context.resources.displayMetrics.density).toInt().coerceAtMost(192)
    private val dispatcher = Dispatchers.IO.limitedParallelism(4)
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
            val bitmap = readDisk(file) ?: decode(song)?.also { writeDisk(file, it) }
            if (bitmap == null) missing += key else memory.put(key, bitmap)
            bitmap
        }
    }

    // MediaStore can reuse ids after a rescan; the date keeps old covers from matching.
    private fun key(song: Song) = "${song.id}-${song.dateAdded}"

    private fun readDisk(file: File): Bitmap? {
        if (!file.exists()) return null
        file.setLastModified(System.currentTimeMillis())
        return BitmapFactory.decodeFile(file.path)
    }

    private fun decode(song: Song): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= 29) {
            shrink(resolver.loadThumbnail(Uri.parse(song.contentUri), Size(pixels, pixels), null))
        } else {
            decodeAlbumArt(Uri.parse(song.albumArtUri))
        }
    } catch (_: IOException) {
        null // No cover: the placeholder stays.
    } catch (_: RuntimeException) {
        null // Damaged or unreadable picture.
    }

    private fun decodeAlbumArt(uri: Uri): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        var sample = 1
        while (minOf(options.outWidth, options.outHeight) / (sample * 2) >= pixels) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }?.let(::shrink)
    }

    private fun shrink(source: Bitmap): Bitmap {
        val longest = maxOf(source.width, source.height)
        if (longest <= pixels) return source
        val width = (source.width * pixels / longest).coerceAtLeast(1)
        val height = (source.height * pixels / longest).coerceAtLeast(1)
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
