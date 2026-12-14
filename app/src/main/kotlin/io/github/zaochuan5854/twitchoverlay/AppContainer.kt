package io.github.zaochuan5854.twitchoverlay

import android.content.Context
import io.github.zaochuan5854.twitchoverlay.overlay.OverlaySettingsStore
import io.github.zaochuan5854.twitchoverlay.recent.DataStoreRecentChannelsRepository
import io.github.zaochuan5854.twitchoverlay.recent.RecentChannelsRepository
import io.github.zaochuan5854.twitchoverlay.search.FakeChannelSearch
import io.github.zaochuan5854.twitchoverlay.twitch.search.ChannelSearch

/**
 * 手動 DI 用のコンテナ。Application で 1 つだけ作り、画面から参照する。
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    // TODO: GqlChannelSearch に差し替え
    val channelSearch: ChannelSearch = FakeChannelSearch()

    val recentChannelsRepository: RecentChannelsRepository =
        DataStoreRecentChannelsRepository(appContext)

    val overlaySettingsStore: OverlaySettingsStore = OverlaySettingsStore(appContext)
}
