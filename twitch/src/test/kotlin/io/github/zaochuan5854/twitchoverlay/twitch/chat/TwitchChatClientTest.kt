package io.github.zaochuan5854.twitchoverlay.twitch.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class TwitchChatClientTest {

    private lateinit var server: MockWebServer
    private lateinit var okHttpClient: OkHttpClient

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
        okHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    @AfterEach
    fun tearDown() {
        okHttpClient.dispatcher.executorService.shutdown()
        okHttpClient.connectionPool.evictAll()
        server.close()
    }

    private fun enqueueWebSocket(listener: WebSocketListener) {
        server.enqueue(MockResponse.Builder().webSocketUpgrade(listener).build())
    }

    private fun newClient(
        backoff: BackoffConfig = BackoffConfig(
            initialDelayMillis = 20L,
            maxDelayMillis = 80L,
            jitterRatio = 0.0,
        ),
        idleTimeoutMillis: Long = 60_000L,
        random: Random = Random(12345),
    ): TwitchChatClient = TwitchChatClient(
        okHttpClient = okHttpClient,
        url = server.url("/").toString().replaceFirst("http", "ws"),
        random = random,
        backoff = backoff,
        idleTimeoutMillis = idleTimeoutMillis,
    )

    private fun CoroutineScope.startCollecting(
        client: ChatClient,
        channelLogin: String,
    ): Pair<Channel<ChatEvent>, Job> {
        val events = Channel<ChatEvent>(Channel.UNLIMITED)
        val job = launch {
            client.events(channelLogin).collect { events.send(it) }
        }
        return events to job
    }

    private suspend fun Channel<ChatEvent>.awaitEvent(): ChatEvent =
        withTimeout(5_000L) { receive() }

    private suspend fun ServerWebSocket.consumeHandshake(): List<String> = listOf(
        awaitMessage(),
        awaitMessage(),
        awaitMessage(),
        awaitMessage(),
    )

    @Test
    fun `sends login handshake and emits Connected and Message`() = runBlocking {
        val ws = ServerWebSocket()
        enqueueWebSocket(ws)
        val client = newClient()
        val (events, job) = startCollecting(client, "TestChannel")
        try {
            val socket = ws.awaitOpen()
            val handshake = ws.consumeHandshake()
            assertEquals("CAP REQ :twitch.tv/tags twitch.tv/commands", handshake[0])
            assertEquals("PASS SCHMOOPIIE", handshake[1])
            assertTrue(Regex("NICK justinfan\\d+").matches(handshake[2]), handshake[2])
            assertEquals("JOIN #testchannel", handshake[3])

            socket.send(":tmi.twitch.tv 001 justinfan123 :Welcome, GLHF!")
            socket.send(":justinfan123!justinfan123@justinfan123.tmi.twitch.tv JOIN #testchannel")
            assertEquals(ChatEvent.Connected, events.awaitEvent())

            socket.send(
                "@emotes=25:0-4;id=msg-1 :user!user@user.tmi.twitch.tv " +
                    "PRIVMSG #testchannel :Kappa hello"
            )
            val event = events.awaitEvent() as ChatEvent.Message
            assertEquals(
                ChatMessage(
                    id = "msg-1",
                    text = "Kappa hello",
                    emotes = listOf(EmoteRange(id = "25", start = 0, endInclusive = 4)),
                ),
                event.message,
            )
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `responds to PING with PONG`() = runBlocking {
        val ws = ServerWebSocket()
        enqueueWebSocket(ws)
        val client = newClient()
        val (events, job) = startCollecting(client, "channel")
        try {
            val socket = ws.awaitOpen()
            ws.consumeHandshake()
            socket.send(":justinfan123!justinfan123@justinfan123.tmi.twitch.tv JOIN #channel")
            assertEquals(ChatEvent.Connected, events.awaitEvent())

            socket.send("PING :tmi.twitch.tv")
            assertEquals("PONG :tmi.twitch.tv", ws.awaitMessage())
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `reconnects with backoff after the connection drops`() = runBlocking {
        val first = ServerWebSocket()
        val second = ServerWebSocket()
        enqueueWebSocket(first)
        enqueueWebSocket(second)
        val client = newClient()
        val (events, job) = startCollecting(client, "channel")
        try {
            val firstSocket = first.awaitOpen()
            first.consumeHandshake()
            firstSocket.send(":justinfan123!justinfan123@justinfan123.tmi.twitch.tv JOIN #channel")
            assertEquals(ChatEvent.Connected, events.awaitEvent())

            firstSocket.close(1001, "bye")

            val disconnected = events.awaitEvent() as ChatEvent.Disconnected
            assertNull(disconnected.cause)

            val secondSocket = second.awaitOpen()
            second.consumeHandshake()
            secondSocket.send(":justinfan123!justinfan123@justinfan123.tmi.twitch.tv JOIN #channel")
            assertEquals(ChatEvent.Connected, events.awaitEvent())
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `reconnects immediately when RECONNECT is received`() = runBlocking {
        val first = ServerWebSocket()
        val second = ServerWebSocket()
        enqueueWebSocket(first)
        enqueueWebSocket(second)
        val client = newClient()
        val (events, job) = startCollecting(client, "channel")
        try {
            val firstSocket = first.awaitOpen()
            first.consumeHandshake()
            firstSocket.send(":justinfan123!justinfan123@justinfan123.tmi.twitch.tv JOIN #channel")
            assertEquals(ChatEvent.Connected, events.awaitEvent())

            firstSocket.send(":tmi.twitch.tv RECONNECT")

            val disconnected = events.awaitEvent() as ChatEvent.Disconnected
            assertEquals(null, disconnected.cause)

            val secondSocket = second.awaitOpen()
            second.consumeHandshake()
            secondSocket.send(":justinfan123!justinfan123@justinfan123.tmi.twitch.tv JOIN #channel")
            assertEquals(ChatEvent.Connected, events.awaitEvent())
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `reconnects when nothing is received for the idle timeout`() = runBlocking {
        val first = ServerWebSocket()
        val second = ServerWebSocket()
        enqueueWebSocket(first)
        enqueueWebSocket(second)
        val client = newClient(idleTimeoutMillis = 200L)
        val (events, job) = startCollecting(client, "channel")
        try {
            val firstSocket = first.awaitOpen()
            first.consumeHandshake()
            firstSocket.send(":justinfan123!justinfan123@justinfan123.tmi.twitch.tv JOIN #channel")
            assertEquals(ChatEvent.Connected, events.awaitEvent())

            val disconnected = events.awaitEvent() as ChatEvent.Disconnected
            assertTrue(disconnected.cause is java.io.IOException)

            val secondSocket = second.awaitOpen()
            second.consumeHandshake()
            secondSocket.send(":justinfan123!justinfan123@justinfan123.tmi.twitch.tv JOIN #channel")
            assertEquals(ChatEvent.Connected, events.awaitEvent())
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `cancelling collection closes the WebSocket`() = runBlocking {
        val ws = ServerWebSocket()
        enqueueWebSocket(ws)
        val client = newClient()
        val events = Channel<ChatEvent>(Channel.UNLIMITED)
        val job = launch {
            client.events("channel").collect { events.send(it) }
        }
        val socket = ws.awaitOpen()
        ws.consumeHandshake()
        socket.send(":justinfan123!justinfan123@justinfan123.tmi.twitch.tv JOIN #channel")
        assertEquals(ChatEvent.Connected, events.awaitEvent())

        job.cancelAndJoin()

        ws.awaitClosed()
        assertTrue(job.isCancelled)
    }

    private class ServerWebSocket : WebSocketListener() {
        private val opened = CompletableDeferred<WebSocket>()
        private val messages = Channel<String>(Channel.UNLIMITED)
        private val closed = CompletableDeferred<Unit>()

        suspend fun awaitOpen(): WebSocket = withTimeout(5_000L) { opened.await() }

        suspend fun awaitMessage(): String = withTimeout(5_000L) { messages.receive() }

        suspend fun awaitClosed() {
            withTimeout(5_000L) { closed.await() }
            // Give the client a moment to finish its cancellation cleanup.
            delay(10)
        }

        override fun onOpen(webSocket: WebSocket, response: Response) {
            opened.complete(webSocket)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            messages.trySend(text)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            closed.complete(Unit)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            closed.complete(Unit)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            closed.complete(Unit)
        }
    }
}
