package app.pinimage.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import app.pinimage.float.EpubBookSource
import app.pinimage.float.MediaKind
import app.pinimage.float.PdfPageSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** Small pictures for the library and the board list. Full-size bitmaps are left to the pins that need them. */
object Thumbnails {
    private const val SIZE = 420
    private const val CACHE_BYTES = 24 * 1024 * 1024
    private val decoding = Semaphore(3)
    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun evict(uri: String) {
        cache.remove(uri)
    }

    fun cached(uri: String): Bitmap? = cache.get(uri)

    suspend fun load(context: Context, uri: String, kind: MediaKind): Bitmap? = cache.get(uri) ?: withContext(Dispatchers.IO) {
        decoding.withPermit {
            cache.get(uri) ?: runCatching { decode(context, uri, kind) }.getOrNull()?.also { cache.put(uri, it) }
        }
    }

    private suspend fun decode(context: Context, uri: String, kind: MediaKind): Bitmap? = when (kind) {
        MediaKind.Pdf -> PdfPageSource.open(context, uri)?.use { source -> if (source.pages.isEmpty()) null else source.render(0, SIZE) }
        MediaKind.Epub -> EpubBookSource.prepare(context, uri)?.coverFile?.let(::decodeFile)
        MediaKind.Image -> {
            val parsed = Uri.parse(uri)
            if (parsed.scheme == "file" && !PersistentImageStore.honoursCamera(File(parsed.path.orEmpty()))) decodeFile(File(parsed.path.orEmpty()))
            else ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, parsed)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize(sample(info.size.width, info.size.height))
            }
        }
    }

    private fun decodeFile(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample(bounds.outWidth, bounds.outHeight) })
    }

    /** The largest step that still leaves the shorter side at [SIZE] or more. */
    internal fun sample(width: Int, height: Int): Int =
        generateSequence(1) { it * 2 }.takeWhile { minOf(width, height) / it >= SIZE }.lastOrNull() ?: 1
}

@Composable
fun rememberThumbnail(uri: String, kind: MediaKind): State<Bitmap?> {
    val context = LocalContext.current.applicationContext
    return produceState(Thumbnails.cached(uri), uri) { value = Thumbnails.load(context, uri, kind) }
}
