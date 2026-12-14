package io.github.zaochuan5854.twitchoverlay.twitch.chat

/**
 * 1 件のチャットコメント (PRIVMSG)。ユーザー名は保持しない。
 *
 * @property id IRCv3 タグ `id` (メッセージ ID)。無ければ空文字。
 * @property text 本文。
 * @property emotes 本文中のエモート位置。開始位置の昇順。
 */
data class ChatMessage(
    val id: String,
    val text: String,
    val emotes: List<EmoteRange>,
)

/**
 * 本文中のエモート 1 か所。
 *
 * 位置は **Unicode コードポイント単位** (UTF-16 の char 単位ではない)。Twitch の `emotes` タグと同じ数え方。
 *
 * @property id エモート ID。画像 URL は `https://static-cdn.jtvnw.net/emoticons/v2/{id}/default/dark/{1.0|2.0|3.0}`。
 * @property start 開始位置 (コードポイント、含む)。
 * @property endInclusive 終了位置 (コードポイント、含む)。
 */
data class EmoteRange(
    val id: String,
    val start: Int,
    val endInclusive: Int,
)

/** [ChatClient.events] が流すイベント。 */
sealed interface ChatEvent {
    /** チャンネルへの JOIN が完了した (再接続後も毎回流す)。 */
    data object Connected : ChatEvent

    /** 接続が切れた。この後、自動で再接続を試みる。 */
    data class Disconnected(val cause: Throwable?) : ChatEvent

    data class Message(val message: ChatMessage) : ChatEvent
}
