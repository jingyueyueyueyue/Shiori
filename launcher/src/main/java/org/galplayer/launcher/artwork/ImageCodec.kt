package org.galplayer.launcher.artwork

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream

object ImageCodec {
    data class Key(val source: String, val maximumSide: Int, val revision: Long)

    private val budgetKiB = minOf(24 * 1024L, Runtime.getRuntime().maxMemory() / 8192).toInt()
    private val memoryCache = object : LruCache<Key, Bitmap>(budgetKiB) {
        override fun sizeOf(key: Key, value: Bitmap): Int =
            (value.allocationByteCount + 1023) / 1024
    }
    private val localLoads = Dispatchers.IO.limitedParallelism(2)
    private val remoteLoads = Dispatchers.IO.limitedParallelism(2)
    private val localLocks = Array(32) { Mutex() }
    private val remoteLocks = Array(32) { Mutex() }
    private var generation = 0L

    fun cached(key: Key): Bitmap? = memoryCache.get(key)

    fun invalidate(source: String? = null) = synchronized(memoryCache) {
        ++generation
        if (source == null) memoryCache.evictAll()
        else memoryCache.snapshot().keys.filter { it.source == source }.forEach { memoryCache.remove(it) }
    }

    suspend fun load(key: Key, remote: Boolean, read: () -> Bitmap?): Bitmap? {
        // Only one decoder for identical visible cards. Don't hold the cache
        // lock during I/O, and don't repopulate the cache after a clear.
        val locks = if (remote) remoteLocks else localLocks
        val lock = locks[(key.hashCode() and Int.MAX_VALUE) % locks.size]
        return lock.withLock {
            cached(key)?.let { return@withLock it }
            val start = synchronized(memoryCache) { generation }
            withContext(if (remote) remoteLoads else localLoads) {
                read()?.also { bitmap ->
                    bitmap.prepareToDraw()
                    synchronized(memoryCache) {
                        if (start == generation) memoryCache.put(key, bitmap)
                    }
                }
            }
        }
    }

    fun readLimited(input: InputStream, maximumBytes: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(maximumBytes, 64 * 1024))
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = input.read(buffer, 0, minOf(buffer.size, maximumBytes - output.size()))
            if (count < 0) break
            if (count == 0) {
                if (output.size() == maximumBytes) break
                continue
            }
            output.write(buffer, 0, count)
            if (output.size() == maximumBytes) break
        }
        return output.toByteArray()
    }

    fun decode(bytes: ByteArray, maximumSide: Int = 900): Bitmap? =
        decodeSampled(maximumSide) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }

    fun decodeFile(path: String, maximumSide: Int): Bitmap? =
        decodeSampled(maximumSide) { BitmapFactory.decodeFile(path, it) }

    private inline fun decodeSampled(maximumSide: Int, read: (BitmapFactory.Options) -> Bitmap?): Bitmap? = runCatching {
        require(maximumSide > 0)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        read(bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maximumSide * 2 || bounds.outHeight / sample > maximumSide * 2) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        read(options)?.let { source ->
            if (source.width <= maximumSide && source.height <= maximumSide) source
            else {
                val scale = maximumSide.toFloat() / maxOf(source.width, source.height)
                Bitmap.createScaledBitmap(source, (source.width * scale).toInt().coerceAtLeast(1),
                    (source.height * scale).toInt().coerceAtLeast(1), true).also { scaled ->
                    if (scaled !== source) source.recycle()
                }
            }
        }
    }.getOrNull()
}
