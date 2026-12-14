package io.github.zaochuan5854.twitchoverlay.twitch.search

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class GqlChannelSearchTest {

    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OkHttpClient()
    }

    @AfterEach
    fun tearDown() {
        closeClient(client)
        server.close()
    }

    private fun closeClient(httpClient: OkHttpClient) {
        httpClient.dispatcher.executorService.shutdown()
        httpClient.connectionPool.evictAll()
    }

    private fun newSearch(httpClient: OkHttpClient = client): GqlChannelSearch =
        GqlChannelSearch(httpClient, server.url("/gql").toString())

    private fun responseWithEdges(edgesJson: String): MockResponse =
        MockResponse.Builder()
            .code(200)
            .addHeader("Content-Type", "application/json")
            .body("""[{"data":{"searchFor":{"channels":{"edges":[$edgesJson]}}}}]""")
            .build()

    @Test
    fun `request has expected headers and body`() = runTest {
        server.enqueue(responseWithEdges(""))

        val results = newSearch().search("shroud")

        assertTrue(results.isEmpty())
        val request = server.takeRequest(5, TimeUnit.SECONDS)
        assertNotNull(request)
        assertEquals("POST", request!!.method)
        assertEquals("/gql", request.url.encodedPath)
        assertEquals("kimne78kx3ncx6brgo4mv6wki5h1ko", request.headers["Client-ID"])
        assertEquals("application/json", request.headers["Content-Type"])

        val body = Json.parseToJsonElement(request.body!!.utf8()) as JsonArray
        assertEquals(1, body.size)
        val operation = body[0] as JsonObject
        assertEquals("SearchResultsPage_SearchResults", operation["operationName"]!!.jsonPrimitive.content)
        val variables = operation["variables"]!!.jsonObject
        assertEquals("shroud", variables["userQuery"]!!.jsonPrimitive.content)
        assertEquals("web", variables["platform"]!!.jsonPrimitive.content)
        assertEquals(EXPECTED_QUERY, operation["query"]!!.jsonPrimitive.content)
    }

    @Test
    fun `response is parsed and sorted live first by viewers descending`() = runTest {
        server.enqueue(
            responseWithEdges(
                listOf(
                    """{"item":{"id":"1","login":"offline1","displayName":"Offline 1","profileImageURL":null,"stream":null}}""",
                    """{"item":{"id":"2","login":"live50","displayName":"Live 50","profileImageURL":"https://img/2.png","stream":{"id":"s2","type":"live","viewersCount":50,"title":"T2","game":{"displayName":"G2"}}}}""",
                    """{"item":{}}""",
                    """{"item":{"__typename":"Video","id":"9","login":"notuser","displayName":"Not User"}}""",
                    """{"item":{"id":"3","login":"offline2","displayName":"Offline 2","profileImageURL":"https://img/3.png","stream":null}}""",
                    """{"item":{"id":"4","login":"live200","displayName":"Live 200","profileImageURL":null,"stream":{"id":"s4","type":"live","viewersCount":200,"title":"T4","game":{"displayName":"G4"}}}}""",
                    """{"item":{"__typename":"User","id":"5","login":"live50b","displayName":"Live 50 B","profileImageURL":null,"stream":{"id":"s5","type":"live","viewersCount":50,"title":"T5","game":{"displayName":"G5"}}}}""",
                ).joinToString(","),
            ),
        )

        val results = newSearch().search("live")

        assertEquals(
            listOf("4", "2", "5", "1", "3"),
            results.map { it.id },
        )
        assertEquals("live200", results[0].login)
        assertEquals("Live 50", results[1].displayName)
        assertEquals("https://img/2.png", results[1].profileImageUrl)
        assertEquals(LiveStream(viewersCount = 50, title = "T2", gameName = "G2"), results[1].stream)
        assertTrue(results[0].isLive)
        assertNull(results[3].stream)
        assertFalse(results[3].isLive)
        assertEquals("https://img/3.png", results[4].profileImageUrl)
    }

    @Test
    fun `sortSearchResults places live by viewers then offline in api order`() {
        val results = listOf(
            ChannelSearchResult("off1", "off1", "Off 1", null, null),
            ChannelSearchResult("live10", "live10", "Live 10", null, LiveStream(10, null, null)),
            ChannelSearchResult("off2", "off2", "Off 2", null, null),
            ChannelSearchResult("live100", "live100", "Live 100", null, LiveStream(100, null, null)),
            ChannelSearchResult("live10b", "live10b", "Live 10 B", null, LiveStream(10, null, null)),
        )

        assertEquals(
            listOf("live100", "live10", "live10b", "off1", "off2"),
            sortSearchResults(results).map { it.id },
        )
    }

    @Test
    fun `nullable profile image title and game are parsed as null`() = runTest {
        server.enqueue(
            responseWithEdges(
                """{"item":{"id":"1","login":"foo","displayName":"Foo","profileImageURL":null,"stream":{"id":"s1","type":"live","viewersCount":123,"title":null,"game":null}}}""",
            ),
        )

        val results = newSearch().search("foo")

        assertEquals(1, results.size)
        val result = results.single()
        assertEquals("1", result.id)
        assertEquals("foo", result.login)
        assertEquals("Foo", result.displayName)
        assertNull(result.profileImageUrl)
        assertTrue(result.isLive)
        assertEquals(LiveStream(viewersCount = 123, title = null, gameName = null), result.stream)
    }

    @Test
    fun `game displayName null is parsed as null`() = runTest {
        server.enqueue(
            responseWithEdges(
                """{"item":{"id":"1","login":"foo","displayName":"Foo","profileImageURL":"https://img/1.png","stream":{"id":"s1","type":"live","viewersCount":5,"title":"Title","game":{"displayName":null}}}}""",
            ),
        )

        val results = newSearch().search("foo")

        assertEquals(LiveStream(viewersCount = 5, title = "Title", gameName = null), results.single().stream)
    }

    @Test
    fun `errors response throws ChannelSearchException`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""[{"errors":[{"message":"Something went wrong"}],"data":null}]""")
                .build(),
        )

        assertThrows<ChannelSearchException> {
            newSearch().search("foo")
        }
    }

    @Test
    fun `http 500 throws ChannelSearchException`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(500)
                .body("""[{"data":{"searchFor":{"channels":{"edges":[]}}}}]""")
                .build(),
        )

        assertThrows<ChannelSearchException> {
            newSearch().search("foo")
        }
    }

    @Test
    fun `malformed json throws ChannelSearchException`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""[{"data":""")
                .build(),
        )

        assertThrows<ChannelSearchException> {
            newSearch().search("foo")
        }
    }

    @Test
    fun `unexpected json shape throws ChannelSearchException`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""[{"data":{}}]""")
                .build(),
        )

        assertThrows<ChannelSearchException> {
            newSearch().search("foo")
        }
    }

    @Test
    fun `empty edges returns empty list`() = runTest {
        server.enqueue(responseWithEdges(""))

        val results = newSearch().search("nothing")

        assertTrue(results.isEmpty())
    }

    @Test
    fun `blank query returns empty list without network request`() = runTest {
        val results = newSearch().search("   \t\n")

        assertTrue(results.isEmpty())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `cancelling search cancels the OkHttp call`() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""[{"data":{"searchFor":{"channels":{"edges":[]}}}}]""")
                .headersDelay(10, TimeUnit.SECONDS)
                .build(),
        )
        val callStarted = CompletableDeferred<Call>()
        val listeningClient = OkHttpClient.Builder()
            .eventListener(object : EventListener() {
                override fun requestHeadersStart(call: Call) {
                    callStarted.complete(call)
                }
            })
            .build()
        try {
            val search = newSearch(listeningClient)
            val job = launch(Dispatchers.Default) {
                try {
                    search.search("foo")
                } catch (e: CancellationException) {
                    throw e
                }
            }
            val call = withTimeout(5_000) { callStarted.await() }
            assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            job.cancel()
            job.join()
            assertTrue(call.isCanceled())
        } finally {
            closeClient(listeningClient)
        }
    }

    companion object {
        private const val EXPECTED_QUERY =
            "query SearchResultsPage_SearchResults(\$userQuery: String!, \$platform: String!) " +
                "{ searchFor(userQuery: \$userQuery, platform: \$platform) { channels { edges { item " +
                "{ ... on User { id login displayName profileImageURL(width: 70) stream { id type " +
                "viewersCount title game { displayName } } } } } } } }"
    }
}
