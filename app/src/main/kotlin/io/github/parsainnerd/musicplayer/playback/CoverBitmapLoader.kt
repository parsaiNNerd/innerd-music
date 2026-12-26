package io.github.parsainnerd.musicplayer.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Size
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.Executors

private const val COVER_PIXELS = 512

/** Downsampled covers for the notification and lock screen. */
@OptIn(UnstableApi::class)
class CoverBitmapLoader(context: Context) : BitmapLoader {
    private val resolver = context.contentResolver
    private val executor = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())

    override fun supportsMimeType(mimeType: String) = mimeType.startsWith("image/")

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = executor.submit(
        Callable {
            decodeSampled { BitmapFactory.decodeByteArray(data, 0, data.size, it) }
        },
    )

    /** From Android 10 the uri is the song itself; before that, its album art. */
    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = executor.submit(
        Callable {
            if (Build.VERSION.SDK_INT >= 29) {
                resolver.loadThumbnail(uri, Size(COVER_PIXELS, COVER_PIXELS), null)
            } else {
                decodeSampled { options ->
                    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                }
            }
        },
    )

    private fun decodeSampled(decode: (BitmapFactory.Options) -> Bitmap?): Bitmap {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        decode(options)
        var sample = 1
        while (maxOf(options.outWidth, options.outHeight) / sample > COVER_PIXELS * 2) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        return decode(options) ?: throw IOException("Unreadable cover")
    }

    fun release() = executor.shutdown()
}
