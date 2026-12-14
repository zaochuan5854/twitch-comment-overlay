package io.github.zaochuan5854.twitchoverlay.search

import io.github.zaochuan5854.twitchoverlay.twitch.search.ChannelSearch
import io.github.zaochuan5854.twitchoverlay.twitch.search.ChannelSearchResult
import io.github.zaochuan5854.twitchoverlay.twitch.search.LiveStream

/**
 * 開発用のダミー検索実装。本物の GqlChannelSearch ができるまで差し込む。
 *
 * テストからも検索結果や例外を差し替えて使えるように [onSearch] を受け取る。
 */
class FakeChannelSearch(
    private val onSearch: suspend (String) -> List<ChannelSearchResult> = { DEFAULT_RESULTS },
) : ChannelSearch {
    override suspend fun search(query: String): List<ChannelSearchResult> = onSearch(query)

    companion object {
        val DEFAULT_RESULTS: List<ChannelSearchResult> = listOf(
            ChannelSearchResult(
                id = "1001",
                login = "zaochuan",
                displayName = "Zaochuan",
                profileImageUrl = null,
                stream = LiveStream(
                    viewersCount = 12_345,
                    title = "雑談配信しています",
                    gameName = "Just Chatting",
                ),
            ),
            ChannelSearchResult(
                id = "1002",
                login = "twitch_dev",
                displayName = "TwitchDev",
                profileImageUrl = null,
                stream = LiveStream(
                    viewersCount = 2_340,
                    title = "新作ゲームを初見プレイ",
                    gameName = "Minecraft",
                ),
            ),
            ChannelSearchResult(
                id = "1003",
                login = "offline_channel",
                displayName = "Offline Channel",
                profileImageUrl = null,
                stream = null,
            ),
            ChannelSearchResult(
                id = "1004",
                login = "streamer_jp",
                displayName = "配信者JP",
                profileImageUrl = null,
                stream = null,
            ),
        )
    }
}
