package io.github.zaochuan5854.twitchoverlay.twitch.search

import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 非公式の Twitch GQL を使った [ChannelSearch] の実装 (ログイン不要)。
 */
class GqlChannelSearch(
    private val client: OkHttpClient = OkHttpClient(),
    private val endpoint: String = DEFAULT_ENDPOINT,
) : ChannelSearch {

    override suspend fun search(query: String): List<ChannelSearchResult> {
        if (query.isBlank()) return emptyList()

        val request = buildRequest(query)
        val body = execute(request)
        return sortSearchResults(parseResponse(body))
    }

    private fun buildRequest(query: String): Request {
        val payload = json.encodeToString(
            listOf(
                GqlRequest(
                    operationName = OPERATION_NAME,
                    variables = SearchVariables(userQuery = query, platform = "web"),
                    query = QUERY,
                ),
            ),
        )
        return Request.Builder()
            .url(endpoint)
            .header("Client-ID", CLIENT_ID)
            .post(payload.encodeToByteArray().toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    private suspend fun execute(request: Request): String = coroutineScope {
        val call = client.newCall(request)
        val completed = AtomicBoolean(false)
        val cancelWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } catch (e: CancellationException) {
                if (!completed.get()) {
                    call.cancel()
                }
                throw e
            }
        }
        try {
            withContext(Dispatchers.IO) {
                call.execute().use { response ->
                    if (response.code != 200) {
                        throw ChannelSearchException("HTTP error: ${response.code}")
                    }
                    response.body.string()
                }
            }
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            throw ChannelSearchException("Network error", e)
        } finally {
            completed.set(true)
            cancelWatcher.cancel()
        }
    }

    private fun parseResponse(body: String): List<ChannelSearchResult> {
        val root = try {
            json.parseToJsonElement(body)
        } catch (e: SerializationException) {
            throw ChannelSearchException("Invalid JSON response", e)
        } catch (e: IllegalArgumentException) {
            throw ChannelSearchException("Invalid JSON response", e)
        }

        if (root !is JsonArray) {
            throw ChannelSearchException("Unexpected response shape")
        }
        if (root.isEmpty()) {
            throw ChannelSearchException("Empty response")
        }
        root.forEach { element ->
            if (element is JsonObject && element.hasErrors()) {
                throw ChannelSearchException("GraphQL errors in response")
            }
        }
        val first = root[0] as? JsonObject
            ?: throw ChannelSearchException("Unexpected response shape")

        val response = try {
            json.decodeFromJsonElement<GqlResponse>(first)
        } catch (e: SerializationException) {
            throw ChannelSearchException("Invalid response structure", e)
        } catch (e: IllegalArgumentException) {
            throw ChannelSearchException("Invalid response structure", e)
        }

        val edges = response.data?.searchFor?.channels?.edges
            ?: throw ChannelSearchException("Missing search results")
        return edges.mapNotNull { edge -> edge.item?.toResult() }
    }

    private fun GqlChannelItem.toResult(): ChannelSearchResult? {
        if (typename != null && typename != "User") return null
        val id = id ?: return null
        val login = login ?: return null
        val displayName = displayName ?: return null
        return ChannelSearchResult(
            id = id,
            login = login,
            displayName = displayName,
            profileImageUrl = profileImageUrl,
            stream = stream?.let {
                LiveStream(
                    viewersCount = it.viewersCount ?: 0,
                    title = it.title,
                    gameName = it.game?.displayName,
                )
            },
        )
    }

    private fun JsonObject.hasErrors(): Boolean {
        val errors = this["errors"] ?: return false
        return errors !is JsonNull
    }

    companion object {
        const val DEFAULT_ENDPOINT = "https://gql.twitch.tv/gql"

        internal const val CLIENT_ID = "kimne78kx3ncx6brgo4mv6wki5h1ko"
        internal const val OPERATION_NAME = "SearchResultsPage_SearchResults"
        internal const val QUERY =
            "query SearchResultsPage_SearchResults(\$userQuery: String!, \$platform: String!) " +
                "{ searchFor(userQuery: \$userQuery, platform: \$platform) { channels { edges { item " +
                "{ ... on User { id login displayName profileImageURL(width: 70) stream { id type " +
                "viewersCount title game { displayName } } } } } } } }"

        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
        private val json = Json {
            ignoreUnknownKeys = true
        }
    }
}

/**
 * 検索結果を表示順に並べ替える。
 *
 * 配信中 (視聴者数の降順) → 配信していないチャンネル (元の順)。
 */
internal fun sortSearchResults(results: List<ChannelSearchResult>): List<ChannelSearchResult> {
    val (live, offline) = results.partition { it.isLive }
    return live.sortedByDescending { it.stream!!.viewersCount } + offline
}

@Serializable
private data class GqlRequest(
    val operationName: String,
    val variables: SearchVariables,
    val query: String,
)

@Serializable
private data class SearchVariables(
    val userQuery: String,
    val platform: String,
)

@Serializable
private data class GqlResponse(
    val data: GqlData? = null,
)

@Serializable
private data class GqlData(
    val searchFor: GqlSearchFor? = null,
)

@Serializable
private data class GqlSearchFor(
    val channels: GqlChannels? = null,
)

@Serializable
private data class GqlChannels(
    val edges: List<GqlChannelEdge>? = null,
)

@Serializable
private data class GqlChannelEdge(
    val item: GqlChannelItem? = null,
)

@Serializable
private data class GqlChannelItem(
    @SerialName("__typename")
    val typename: String? = null,
    val id: String? = null,
    val login: String? = null,
    val displayName: String? = null,
    @SerialName("profileImageURL")
    val profileImageUrl: String? = null,
    val stream: GqlStream? = null,
)

@Serializable
private data class GqlStream(
    @SerialName("viewersCount")
    val viewersCount: Int? = null,
    val title: String? = null,
    val game: GqlGame? = null,
)

@Serializable
private data class GqlGame(
    val displayName: String? = null,
)
