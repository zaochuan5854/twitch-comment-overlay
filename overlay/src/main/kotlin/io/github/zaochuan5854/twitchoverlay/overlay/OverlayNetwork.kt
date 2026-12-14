package io.github.zaochuan5854.twitchoverlay.overlay

import okhttp3.OkHttpClient

/** オーバーレイ (サービス) で共有する HTTP クライアント。チャットの WebSocket とエモート画像の取得に使う。 */
internal object OverlayNetwork {
    val okHttpClient: OkHttpClient by lazy { OkHttpClient() }
}
