package com.ollie.fridgegram.core

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decodes the Rust ARGB blobs into Android bitmaps and keeps a small LRU of
 * decoded frames. Loading is single-flight per URL so a scrolling feed does not
 * fire the same request twice.
 */
class ImageLoader(
    private val client: FridgeClient,
    private val scope: CoroutineScope,
) {
    private val cache = object : LruCache<String, ImageBitmap>(128) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = 1
    }

    private val mutex = Mutex()
    private val flights = mutableMapOf<String, CompletableDeferred<ImageBitmap?>>()

    suspend fun load(url: String?, maxPx: Int = 1080): ImageBitmap? {
        if (url.isNullOrBlank()) return null
        val key = "$url#$maxPx"
        cache.get(key)?.let { return it }

        val deferred = mutex.withLock {
            cache.get(key)?.let { return it }
            flights[key] ?: CompletableDeferred<ImageBitmap?>().also { fresh ->
                flights[key] = fresh
                scope.launch {
                    val decoded = runCatching { decode(url, maxPx) }.getOrNull()
                    if (decoded != null) cache.put(key, decoded)
                    mutex.withLock { flights.remove(key) }
                    fresh.complete(decoded)
                }
            }
        }
        return deferred.await()
    }

    private suspend fun decode(url: String, maxPx: Int): ImageBitmap? {
        val bytes = client.fetchImage(url, maxPx) ?: return null
        if (bytes.size < 8) return null
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val width = header.int
        val height = header.int
        if (width <= 0 || height <= 0 || width > 4096 || height > 4096) return null
        val expected = width.toLong() * height.toLong() * 4L
        if (expected > Int.MAX_VALUE || bytes.size.toLong() < 8L + expected) return null

        val pixels = ByteBuffer.wrap(bytes, 8, expected.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(pixels)
        return bitmap.asImageBitmap()
    }
}
