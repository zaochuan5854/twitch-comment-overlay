package io.github.zaochuan5854.twitchoverlay

import android.content.Context
import io.github.zaochuan5854.twitchoverlay.overlay.OverlaySettingsStore
import io.github.zaochuan5854.twitchoverlay.recent.DataStoreRecentChannelsRepository
import io.github.zaochuan5854.twitchoverlay.recent.RecentChannelsRepository
import io.github.zaochuan5854.twitchoverlay.twitch.search.ChannelSearch
import io.github.zaochuan5854.twitchoverlay.twitch.search.GqlChannelSearch
import okhttp3.OkHttpClient

/**
 * 手動 DI 用のコンテナ。Application で 1 つだけ作り、画面から参照する。
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /** アプリ内で共有する HTTP クライアント (接続プールとスレッドを使い回す)。 */
    val okHttpClient: OkHttpClient = OkHttpClient()

    val channelSearch: ChannelSearch = GqlChannelSearch(okHttpClient)

    val recentChannelsRepository: RecentChannelsRepository =
        DataStoreRecentChannelsRepository(appContext)

    val overlaySettingsStore: OverlaySettingsStore = OverlaySettingsStore(appContext)
}
