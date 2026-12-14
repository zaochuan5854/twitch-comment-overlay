package io.github.zaochuan5854.twitchoverlay.twitch.search

/**
 * 配信者 (チャンネル) の検索。
 */
interface ChannelSearch {
    /**
     * [query] でチャンネルを検索する。
     *
     * 戻り値は表示順に並べ替え済み: 配信中 (視聴者数の降順) → 配信していないチャンネル (API の順)。
     * [query] が空白だけなら空リストを返し、通信しない。
     *
     * @throws ChannelSearchException 通信エラー、HTTP エラー、GraphQL の errors、想定外のレスポンス。
     */
    suspend fun search(query: String): List<ChannelSearchResult>
}

data class ChannelSearchResult(
    val id: String,
    /** チャットの接続に使うログイン名 (小文字)。 */
    val login: String,
    val displayName: String,
    val profileImageUrl: String?,
    /** 配信中なら非 null。 */
    val stream: LiveStream?,
) {
    val isLive: Boolean get() = stream != null
}

data class LiveStream(
    val viewersCount: Int,
    val title: String?,
    val gameName: String?,
)

class ChannelSearchException(message: String, cause: Throwable? = null) : Exception(message, cause)
