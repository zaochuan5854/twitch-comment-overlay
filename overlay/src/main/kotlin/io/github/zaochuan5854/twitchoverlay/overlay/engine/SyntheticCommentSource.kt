package io.github.zaochuan5854.twitchoverlay.overlay.engine

import io.github.zaochuan5854.twitchoverlay.twitch.chat.ChatMessage
import io.github.zaochuan5854.twitchoverlay.twitch.chat.EmoteRange
import kotlin.math.ceil
import kotlin.random.Random
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive

/** 擬似コメントに含める Twitch エモート。id は画像 URL のエモート ID。 */
data class SyntheticEmote(val id: String, val name: String)

/**
 * 計測用の擬似コメントを生成する。ネットワークは使わない。
 *
 * 乱数は差し替え可能。同じ seed から作った 2 つのインスタンスは同じ列を生成する。
 */
class SyntheticCommentSource(
    private val random: Random = Random.Default,
) {
    constructor(seed: Long) : this(Random(seed))

    /**
     * [ratePerSec] 件/秒で、長さがばらついた日本語・英語・絵文字混じりのコメントを流す Flow。
     * 一部 (20%) に実在のエモートを含め、[ChatMessage.emotes] にコードポイント単位の位置を付ける。
     *
     * 間隔は [delay] で作るので、`kotlinx-coroutines-test` の仮想時間で動かせる。
     */
    fun messages(ratePerSec: Double): Flow<ChatMessage> {
        require(ratePerSec.isFinite() && ratePerSec > 0.0) {
            "ratePerSec must be finite and positive: $ratePerSec"
        }
        return flow {
            var sequence = 0
            var previousTargetMs = 0L
            while (currentCoroutineContext().isActive) {
                val targetMs = ceil((sequence + 1) * 1_000.0 / ratePerSec - 1e-9)
                    .toLong()
                    .coerceAtLeast(0L)
                val waitMs = targetMs - previousTargetMs
                if (waitMs > 0L) delay(waitMs)
                previousTargetMs = targetMs
                emit(generateMessage(sequence))
                sequence++
            }
        }
    }

    private fun generateMessage(sequence: Int): ChatMessage {
        val emote = if (random.nextInt(100) < EMOTE_PROBABILITY_PERCENT) {
            EMOTES[random.nextInt(EMOTES.size)]
        } else {
            null
        }

        val tokens = ArrayList<Word>()
        var emoteIndex = -1
        var textLength = 0
        if (emote != null) {
            tokens.add(Word(emote.name, emote.name.codePointCount(0, emote.name.length)))
            emoteIndex = 0
            textLength = tokens[0].codePoints
        }

        val targetLength = if (emote != null) {
            random.nextInt(maxOf(MIN_TEXT_CODE_POINTS, textLength), MAX_TEXT_CODE_POINTS + 1)
        } else {
            random.nextInt(MIN_TEXT_CODE_POINTS, MAX_TEXT_CODE_POINTS + 1)
        }

        while (tokens.size < MAX_TOKENS && textLength < targetLength) {
            val space = if (tokens.isEmpty()) 0 else 1
            val maxTokenLength = MAX_TEXT_CODE_POINTS - textLength - space
            if (maxTokenLength <= 0) break
            val targetTokenLength = targetLength - textLength - space
            val fitting = WORDS.filter { it.codePoints <= maxTokenLength }
            if (fitting.isEmpty()) break
            val preferred = if (targetTokenLength > 0) {
                fitting.filter { it.codePoints <= targetTokenLength }
            } else {
                emptyList()
            }
            val pool = preferred.ifEmpty { fitting }
            val word = pool[random.nextInt(pool.size)]
            val insertAt = random.nextInt(0, tokens.size + 1)
            tokens.add(insertAt, word)
            if (emoteIndex >= insertAt) emoteIndex++
            textLength += word.codePoints + space
        }

        // 絵文字 1 文字だけなどで 3 コードポイント未満になったら足す。
        while (textLength < MIN_TEXT_CODE_POINTS && tokens.size < MAX_TOKENS) {
            val space = if (tokens.isEmpty()) 0 else 1
            val needed = MIN_TEXT_CODE_POINTS - textLength - space
            val fitting = WORDS.filter {
                it.codePoints >= needed &&
                    textLength + space + it.codePoints <= MAX_TEXT_CODE_POINTS
            }
            if (fitting.isEmpty()) break
            val word = fitting[random.nextInt(fitting.size)]
            val insertAt = random.nextInt(0, tokens.size + 1)
            tokens.add(insertAt, word)
            if (emoteIndex >= insertAt) emoteIndex++
            textLength += word.codePoints + space
        }

        val text = tokens.joinToString(separator = " ") { it.text }
        val emotes = if (emote != null && emoteIndex >= 0) {
            var offset = 0
            var range: EmoteRange? = null
            for (i in tokens.indices) {
                if (i > 0) offset += 1
                val token = tokens[i]
                if (i == emoteIndex) {
                    range = EmoteRange(
                        id = emote.id,
                        start = offset,
                        endInclusive = offset + token.codePoints - 1,
                    )
                }
                offset += token.codePoints
            }
            listOfNotNull(range)
        } else {
            emptyList()
        }
        return ChatMessage(
            id = "synthetic-$sequence",
            text = text,
            emotes = emotes,
        )
    }

    private data class Word(val text: String, val codePoints: Int)

    companion object {
        /** 擬似コメントに含める実在の Twitch エモート。 */
        val EMOTES: List<SyntheticEmote> = listOf(
            SyntheticEmote("25", "Kappa"),
            SyntheticEmote("1902", "Keepo"),
            SyntheticEmote("86", "BibleThump"),
            SyntheticEmote("41", "Kreygasm"),
            SyntheticEmote("64138", "SeemsGood"),
            SyntheticEmote("88", "PogChamp"),
        )

        private const val EMOTE_PROBABILITY_PERCENT = 20
        private const val MIN_TEXT_CODE_POINTS = 3
        private const val MAX_TEXT_CODE_POINTS = 40
        private const val MAX_TOKENS = 16

        private val WORDS: List<Word> = listOf(
            // 日本語
            "こんにちは", "草", "ww", "すごい", "ありがとう", "かわいい", "うまい", "えぐい",
            "神", "それな", "初見です", "配信おつ", "最高", "やばい", "おもしろい", "眠い",
            "がんばれ", "おめでとう", "なるほど", "うぇw", "はじめまして", "うますぎ",
            // 英語
            "hello", "nice play", "lol", "gg", "pog", "wow", "good", "stream", "hi chat",
            "no way", "hype", "clip it", "first time", "well played", "oops", "yes", "ok",
            "legend", "let's go", "nice",
            // 絵文字 (サロゲートペアや異体字セレクタを含むものも混ぜる)
            "😀", "😂", "👍", "🎉", "🔥", "😭", "❤️", "👀", "🤔", "✨", "🙏", "🎮",
        ).map { text -> Word(text, text.codePointCount(0, text.length)) }
    }
}
