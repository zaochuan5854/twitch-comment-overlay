package io.github.zaochuan5854.twitchoverlay.overlay.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * エモート画像のメモリキャッシュ ([LruCache]、バイト数で上限) とディスクキャッシュ [diskCacheDir] を持つ。
 *
 * 取得が [timeoutMillis] に間に合わなければ null を返すが、通信は裏で続けてキャッシュに入れる。
 */
internal class EmoteImageStore(
    diskCacheDir: File,
    httpClient: OkHttpClient,
) {
    private val fetcher = EmoteFetcher(httpClient, diskCacheDir)
    private val memoryCache = object : LruCache<String, Bitmap>(MEMORY_CACHE_MAX_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }
    private val decodeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pendingDecodes = ConcurrentHashMap<String, Job>()

    /**
     * [id] の [scale] 版エモート画像を返す。メモリになければディスクまたは通信から取得する。
     * [timeoutMillis] 以内に取得できなければ null を返し、取得はバックグラウンドで続ける。
     */
    suspend fun getBitmap(
        id: String,
        scale: EmoteScale,
        timeoutMillis: Long,
    ): Bitmap? {
        val key = EmoteUrls.cacheKey(id, scale)
        memoryCache.get(key)?.let { return it }

        val bytesDeferred = fetcher.fetchAsync(id, scale)
        val bytes = withTimeoutOrNull(timeoutMillis) { bytesDeferred.await() }
        if (bytes != null) {
            return decodeAndCache(key, bytes)
        }
        if (!bytesDeferred.isCompleted) {
            scheduleBackgroundDecode(key, bytesDeferred)
        }
        return null
    }

    fun close() {
        fetcher.close()
        decodeScope.cancel()
    }

    private fun decodeAndCache(key: String, bytes: ByteArray): Bitmap? {
        // GL の GLUtils でアップロードできるよう、通常の (HARDWARE ではない) ARGB_8888 でデコードする。
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        memoryCache.put(key, bitmap)
        return bitmap
    }

    private fun scheduleBackgroundDecode(key: String, bytesDeferred: Deferred<ByteArray?>) {
        val job = pendingDecodes.computeIfAbsent(key) {
            decodeScope.launch(start = CoroutineStart.LAZY) {
                try {
                    val bytes = bytesDeferred.await()
                    if (bytes != null) {
                        decodeAndCache(key, bytes)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // 取得に失敗したら何もしない。
                } finally {
                    val currentJob = coroutineContext[Job]
                    if (currentJob != null) {
                        pendingDecodes.remove(key, currentJob)
                    }
                }
            }
        }
        job.start()
    }

    private companion object {
        const val MEMORY_CACHE_MAX_BYTES = 8 * 1024 * 1024
    }
}
