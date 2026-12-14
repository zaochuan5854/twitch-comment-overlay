package io.github.zaochuan5854.twitchoverlay.twitch.chat

import kotlinx.coroutines.flow.Flow

/**
 * Twitch チャットの受信クライアント (匿名、閲覧専用)。
 */
interface ChatClient {
    /**
     * [channelLogin] のチャットに匿名で接続し、イベントを流す。
     *
     * - collect を始めたときに接続し、collect をキャンセルしたら切断する (cold Flow)。
     * - 接続が切れたら [ChatEvent.Disconnected] を流し、指数バックオフで自動再接続する。Flow は完了しない。
     * - [channelLogin] は大文字小文字を問わない (内部で小文字にする)。
     */
    fun events(channelLogin: String): Flow<ChatEvent>
}
