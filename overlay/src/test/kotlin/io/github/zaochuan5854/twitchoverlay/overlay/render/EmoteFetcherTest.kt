package io.github.zaochuan5854.twitchoverlay.overlay.render

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class EmoteFetcherTest {

    private lateinit var server: MockWebServer
    private lateinit var okHttpClient: OkHttpClient
    private lateinit var cacheDir: File

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        cacheDir = Files.createTempDirectory("emote-fetcher-test").toFile()
        okHttpClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                val localUrl = server.url(request.url.encodedPath)
                chain.proceed(request.newBuilder().url(localUrl).build())
            }
            .build()
    }

    @After
    fun tearDown() {
        okHttpClient.dispatcher.executorService.shutdown()
        okHttpClient.connectionPool.evictAll()
        server.close()
        cacheDir.deleteRecursively()
    }

    @Test
    fun `concurrent requests for the same emote share one http request`() = runTest {
        val body = "emote-bytes".toByteArray()
        server.enqueue(MockResponse.Builder().body("emote-bytes").build())
        val fetcher = EmoteFetcher(
            httpClient = okHttpClient,
            diskCacheDir = cacheDir,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        try {
            val first = fetcher.fetchAsync("25", EmoteScale.X2)
            val second = fetcher.fetchAsync("25", EmoteScale.X2)
            assertSame(first, second)

            advanceUntilIdle()

            assertArrayEquals(body, first.await())
            assertArrayEquals(body, second.await())
            assertEquals(1, server.requestCount)
            val request = server.takeRequest()
            assertEquals("/emoticons/v2/25/default/dark/2.0", request.url.encodedPath)
        } finally {
            fetcher.close()
        }
    }

    @Test
    fun `separate scales use separate urls and cache entries`() = runTest {
        server.enqueue(MockResponse.Builder().body("small").build())
        server.enqueue(MockResponse.Builder().body("large").build())
        val fetcher = EmoteFetcher(
            httpClient = okHttpClient,
            diskCacheDir = cacheDir,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        try {
            val small = fetcher.fetchAsync("25", EmoteScale.X1)
            val large = fetcher.fetchAsync("25", EmoteScale.X3)
            advanceUntilIdle()

            assertEquals("small", String(small.await()!!))
            assertEquals("large", String(large.await()!!))
            assertEquals(2, server.requestCount)
            assertEquals("/emoticons/v2/25/default/dark/1.0", server.takeRequest().url.encodedPath)
            assertEquals("/emoticons/v2/25/default/dark/3.0", server.takeRequest().url.encodedPath)
        } finally {
            fetcher.close()
        }
    }

    @Test
    fun `suspend fetch returns the body`() = runTest {
        server.enqueue(MockResponse.Builder().body("hello").build())
        val fetcher = EmoteFetcher(
            httpClient = okHttpClient,
            diskCacheDir = cacheDir,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        try {
            val result = async { fetcher.fetch("25", EmoteScale.X1) }
            advanceUntilIdle()
            assertArrayEquals("hello".toByteArray(), result.await())
            assertEquals(1, server.requestCount)
        } finally {
            fetcher.close()
        }
    }

    @Test
    fun `http error returns null`() = runTest {
        server.enqueue(MockResponse.Builder().code(404).body("not found").build())
        val fetcher = EmoteFetcher(
            httpClient = okHttpClient,
            diskCacheDir = cacheDir,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        try {
            val deferred = fetcher.fetchAsync("25", EmoteScale.X1)
            advanceUntilIdle()
            assertNull(deferred.await())
            assertEquals(1, server.requestCount)
        } finally {
            fetcher.close()
        }
    }

    @Test
    fun `http error is not cached and a retry succeeds`() = runTest {
        server.enqueue(MockResponse.Builder().code(500).build())
        server.enqueue(MockResponse.Builder().body("recovered").build())
        val fetcher = EmoteFetcher(
            httpClient = okHttpClient,
            diskCacheDir = cacheDir,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        try {
            val failed = fetcher.fetchAsync("25", EmoteScale.X1)
            advanceUntilIdle()
            assertNull(failed.await())

            val retried = fetcher.fetchAsync("25", EmoteScale.X1)
            advanceUntilIdle()
            assertArrayEquals("recovered".toByteArray(), retried.await())
            assertEquals(2, server.requestCount)
        } finally {
            fetcher.close()
        }
    }

    @Test
    fun `second fetcher reads from disk cache without network`() = runTest {
        server.enqueue(MockResponse.Builder().body("disk-cached").build())
        val first = EmoteFetcher(
            httpClient = okHttpClient,
            diskCacheDir = cacheDir,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        val second = EmoteFetcher(
            httpClient = okHttpClient,
            diskCacheDir = cacheDir,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        try {
            val firstDeferred = first.fetchAsync("25", EmoteScale.X2)
            advanceUntilIdle()
            assertArrayEquals("disk-cached".toByteArray(), firstDeferred.await())
            assertEquals(1, server.requestCount)

            val secondDeferred = second.fetchAsync("25", EmoteScale.X2)
            advanceUntilIdle()
            assertArrayEquals("disk-cached".toByteArray(), secondDeferred.await())
            assertEquals(1, server.requestCount)
        } finally {
            first.close()
            second.close()
        }
    }
}
