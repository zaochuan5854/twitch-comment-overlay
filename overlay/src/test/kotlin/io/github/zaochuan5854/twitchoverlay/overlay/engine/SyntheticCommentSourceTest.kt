package io.github.zaochuan5854.twitchoverlay.overlay.engine

import io.github.zaochuan5854.twitchoverlay.twitch.chat.ChatMessage
import kotlin.random.Random
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SyntheticCommentSourceTest {
    @Test
    fun emitsMessagesAtRequestedRate() = runTest {
        val source = SyntheticCommentSource(Random(1))
        val emitted = mutableListOf<ChatMessage>()
        val job = launch {
            source.messages(ratePerSec = 10.0).collect { emitted.add(it) }
        }
        runCurrent()

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(10, emitted.size)

        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(30, emitted.size)
        job.cancelAndJoin()
    }

    @Test
    fun emitsThirtyPerSecondUsingVirtualTime() = runTest {
        val source = SyntheticCommentSource(Random(2))
        val emitted = mutableListOf<ChatMessage>()
        val job = launch {
            source.messages(30.0).collect { emitted.add(it) }
        }
        runCurrent()

        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(300, emitted.size)
        job.cancelAndJoin()
    }

    @Test
    fun emoteRangesMatchTextCodePoints() = runTest {
        val source = SyntheticCommentSource(Random(42))
        val messages = source.messages(1_000.0).take(400).toList()
        val namesById = SyntheticCommentSource.EMOTES.associate { it.id to it.name }
        var messagesWithEmote = 0
        var hasJapanese = false
        var hasAscii = false
        var hasSurrogatePair = false
        var hasEmoteAfterSurrogatePair = false

        for (message in messages) {
            val text = message.text
            val codePointCount = text.codePointCount(0, text.length)
            assertTrue("length=$codePointCount text=$text", codePointCount in 3..40)
            if (text.any { it.code in 0x3040..0x30FF || it.code in 0x4E00..0x9FFF }) hasJapanese = true
            if (text.any { it.code in 'a'.code..'z'.code || it.code in 'A'.code..'Z'.code }) hasAscii = true
            if (text.any { Character.isSurrogate(it) }) hasSurrogatePair = true

            if (message.emotes.isEmpty()) continue
            messagesWithEmote++
            var previousEnd = -1
            for (range in message.emotes) {
                assertTrue("unsorted or overlapping: ${message.emotes}", range.start > previousEnd)
                assertTrue("range=$range text=$text", range.start in 0 until codePointCount)
                assertTrue("range=$range text=$text", range.endInclusive in range.start until codePointCount)
                val startChar = text.offsetByCodePoints(0, range.start)
                if (startChar != range.start) hasEmoteAfterSurrogatePair = true
                val endChar = text.offsetByCodePoints(startChar, range.endInclusive - range.start + 1)
                val actual = text.substring(startChar, endChar)
                val expectedName = namesById[range.id]
                assertTrue("unknown emote id=${range.id}", expectedName != null)
                assertEquals("text=$text emotes=${message.emotes}", expectedName, actual)
                previousEnd = range.endInclusive
            }
        }

        assertTrue("emote messages=$messagesWithEmote", messagesWithEmote > 0)
        // 期待値は 400 * 20% = 80 件。乱数の偏りを考えても 20..140 に収まるはず。
        assertTrue("emote messages=$messagesWithEmote", messagesWithEmote in 20..140)
        assertTrue("Japanese text was not generated", hasJapanese)
        assertTrue("English text was not generated", hasAscii)
        assertTrue("Emoji (surrogate pair) was not generated", hasSurrogatePair)
        assertTrue("No emote appeared after a surrogate-pair code point", hasEmoteAfterSurrogatePair)
    }

    @Test
    fun sameSeedProducesSameSequence() = runTest {
        val first = SyntheticCommentSource(Random(1234L)).messages(500.0).take(80).toList()
        val second = SyntheticCommentSource(Random(1234L)).messages(500.0).take(80).toList()
        val different = SyntheticCommentSource(Random(4321L)).messages(500.0).take(80).toList()
        assertEquals(first, second)
        assertNotEquals(first, different)
    }

    @Test
    fun seedConstructorIsReproducible() = runTest {
        val first = SyntheticCommentSource(seed = 77L).messages(500.0).take(40).toList()
        val second = SyntheticCommentSource(seed = 77L).messages(500.0).take(40).toList()
        assertEquals(first, second)
    }
}
