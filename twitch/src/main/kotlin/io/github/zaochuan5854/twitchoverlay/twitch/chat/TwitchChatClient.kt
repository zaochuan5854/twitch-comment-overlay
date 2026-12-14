package io.github.zaochuan5854.twitchoverlay.twitch.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

/**
 * 再接続時の指数バックオフの設定。
 *
 * @property initialDelayMillis 最初の失敗後に待つ時間 (ミリ秒)。
 * @property maxDelayMillis 待ち時間の上限 (ミリ秒)。
 * @property jitterRatio ジッタの割合。0.2 なら待ち時間を [0.8, 1.0] 倍の範囲でランダムにする。
 */
data class BackoffConfig(
    val initialDelayMillis: Long = 1_000L,
    val maxDelayMillis: Long = 60_000L,
    val jitterRatio: Double = 0.2,
) {
    init {
        require(initialDelayMillis > 0) { "initialDelayMillis must be positive" }
        require(maxDelayMillis >= initialDelayMillis) { "maxDelayMillis must be >= initialDelayMillis" }
        require(jitterRatio in 0.0..1.0) { "jitterRatio must be in [0, 1]" }
    }
}

/**
 * OkHttp の WebSocket で Twitch IRC に匿名・閲覧専用で接続する [ChatClient]。
 *
 * @param okHttpClient WebSocket の接続に使うクライアント。
 * @param url 接続先 URL。既定は `wss://irc-ws.chat.twitch.tv:443`。
 * @param random `justinfan` の数字とバックオフのジッタに使う乱数。
 * @param backoff 再接続のバックオフ設定。
 * @param idleTimeoutMillis これだけ何も受信しなければ接続が死んだとみなして再接続する。
 */
class TwitchChatClient(
    private val okHttpClient: OkHttpClient = OkHttpClient(),
    private val url: String = DEFAULT_CHAT_URL,
    private val random: Random = Random.Default,
    private val backoff: BackoffConfig = BackoffConfig(),
    private val idleTimeoutMillis: Long = DEFAULT_IDLE_TIMEOUT_MILLIS,
) : ChatClient {

    init {
        require(idleTimeoutMillis > 0) { "idleTimeoutMillis must be positive" }
    }

    override fun events(channelLogin: String): Flow<ChatEvent> = callbackFlow {
        val channel = channelLogin.trim().removePrefix("#").lowercase()
        require(channel.isNotEmpty()) { "channelLogin must not be empty" }

        val activeSocket = AtomicReference<WebSocket?>(null)
        val worker = launch {
            runConnectionLoop(channel, activeSocket)
        }

        awaitClose {
            worker.cancel()
            activeSocket.getAndSet(null)?.let { socket ->
                socket.close(1000, "Client stopped")
                socket.cancel()
            }
        }
    }

    private suspend fun ProducerScope<ChatEvent>.runConnectionLoop(
        channel: String,
        activeSocket: AtomicReference<WebSocket?>,
    ) {
        var nextBackoffMillis = backoff.initialDelayMillis

        while (isActive) {
            val inbound = Channel<String>(Channel.UNLIMITED)
            val nick = "justinfan${random.nextInt(100_000, 1_000_000)}"
            var joined = false
            var reconnectRequested = false
            var disconnectCause: Throwable? = null

            val request = Request.Builder().url(url).build()
            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send("CAP REQ :twitch.tv/tags twitch.tv/commands")
                    webSocket.send("PASS SCHMOOPIIE")
                    webSocket.send("NICK $nick")
                    webSocket.send("JOIN #$channel")
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    inbound.trySend(text)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                    inbound.close()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    inbound.close()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    inbound.close(t)
                }
            }

            var socket: WebSocket? = null
            try {
                val currentSocket = okHttpClient.newWebSocket(request, listener)
                socket = currentSocket
                activeSocket.set(currentSocket)

                receiveLoop@ while (isActive) {
                    val received = withTimeoutOrNull(idleTimeoutMillis) {
                        inbound.receiveCatching()
                    }
                    if (received == null) {
                        disconnectCause = IOException("No data received for $idleTimeoutMillis ms")
                        break
                    }
                    if (received.isClosed) {
                        disconnectCause = received.exceptionOrNull()
                        break
                    }
                    val frame = received.getOrNull() ?: continue
                    val messages = IrcParser.parseFrame(frame)
                    for (message in messages) {
                        when (message.command.uppercase()) {
                            "PING" -> {
                                val token = message.params.firstOrNull()
                                val response = if (token != null) "PONG :$token" else "PONG"
                                currentSocket.send(response)
                            }

                            "PRIVMSG" -> {
                                val target = message.params.firstOrNull()
                                if (target == null || target.equals("#$channel", ignoreCase = true)) {
                                    IrcParser.parseChatMessage(message)?.let { chatMessage ->
                                        send(ChatEvent.Message(chatMessage))
                                    }
                                }
                            }

                            "RECONNECT" -> {
                                reconnectRequested = true
                                break@receiveLoop
                            }

                            "JOIN" -> {
                                val joinedChannel = message.params.firstOrNull()
                                if (joinedChannel != null &&
                                    joinedChannel.removePrefix("#").equals(channel, ignoreCase = true)
                                ) {
                                    if (!joined) {
                                        joined = true
                                        nextBackoffMillis = backoff.initialDelayMillis
                                        send(ChatEvent.Connected)
                                    }
                                }
                            }

                            "366" -> {
                                // RPL_ENDOFNAMES: JOIN 完了の確認 (Twitch は JOIN の echo も送る)。
                                val joinedChannel = message.params.any {
                                    it.equals("#$channel", ignoreCase = true)
                                }
                                if (joinedChannel && !joined) {
                                    joined = true
                                    nextBackoffMillis = backoff.initialDelayMillis
                                    send(ChatEvent.Connected)
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                disconnectCause = e
            } finally {
                activeSocket.compareAndSet(socket, null)
                socket?.close(1000, null)
                socket?.cancel()
            }

            if (!isActive) break

            send(ChatEvent.Disconnected(disconnectCause))

            if (reconnectRequested) {
                nextBackoffMillis = backoff.initialDelayMillis
            } else {
                val waitMillis = jitteredDelay(nextBackoffMillis)
                nextBackoffMillis = nextBackoffValue(nextBackoffMillis)
                delay(waitMillis)
            }
        }
    }

    private fun nextBackoffValue(current: Long): Long {
        val max = backoff.maxDelayMillis
        return if (current > max / 2) max else current * 2
    }

    private fun jitteredDelay(baseMillis: Long): Long {
        val ratio = backoff.jitterRatio
        if (ratio <= 0.0) return baseMillis
        val factor = 1.0 - ratio * random.nextDouble()
        return (baseMillis * factor).toLong().coerceAtLeast(1L)
    }

    companion object {
        const val DEFAULT_CHAT_URL: String = "wss://irc-ws.chat.twitch.tv:443"
        const val DEFAULT_IDLE_TIMEOUT_MILLIS: Long = 6 * 60 * 1_000L
    }
}
