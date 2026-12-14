package io.github.zaochuan5854.twitchoverlay.overlay.render

import io.github.zaochuan5854.twitchoverlay.twitch.chat.ChatMessage
import io.github.zaochuan5854.twitchoverlay.twitch.chat.EmoteRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommentSegmenterTest {

    private fun split(text: String, vararg emotes: EmoteRange): List<CommentSegment> =
        splitComment(ChatMessage(id = "msg", text = text, emotes = emotes.toList()))

    @Test
    fun plainTextIsOneTextSegment() {
        assertEquals(
            listOf(CommentSegment.Text("hello world")),
            split("hello world"),
        )
    }

    @Test
    fun singleEmoteInsideText() {
        assertEquals(
            listOf(
                CommentSegment.Text("hello "),
                CommentSegment.Emote(id = "25", name = "Kappa"),
                CommentSegment.Text("!"),
            ),
            split("hello Kappa!", EmoteRange("25", 6, 10)),
        )
    }

    @Test
    fun multipleEmotesWithTextBetween() {
        val text = "a Kappa b PogChamp c"
        assertEquals(
            listOf(
                CommentSegment.Text("a "),
                CommentSegment.Emote(id = "25", name = "Kappa"),
                CommentSegment.Text(" b "),
                CommentSegment.Emote(id = "88", name = "PogChamp"),
                CommentSegment.Text(" c"),
            ),
            split(
                text,
                EmoteRange("25", 2, 6),
                EmoteRange("88", 10, 17),
            ),
        )
    }

    @Test
    fun adjacentEmotesHaveNoEmptyTextSegment() {
        assertEquals(
            listOf(
                CommentSegment.Emote(id = "25", name = "Kappa"),
                CommentSegment.Emote(id = "88", name = "Pog"),
            ),
            split("KappaPog", EmoteRange("25", 0, 4), EmoteRange("88", 5, 7)),
        )
    }

    @Test
    fun emoteOnlyText() {
        assertEquals(
            listOf(CommentSegment.Emote(id = "25", name = "Kappa")),
            split("Kappa", EmoteRange("25", 0, 4)),
        )
    }

    @Test
    fun surrogatePairsAreCountedAsOneCodePoint() {
        // 😀 = 1 コードポイント (UTF-16 では 2 char)、👍 = 1 コードポイント。
        val text = "\uD83D\uDE00Kappa\uD83D\uDCAF"
        assertEquals(
            listOf(
                CommentSegment.Text("\uD83D\uDE00"),
                CommentSegment.Emote(id = "25", name = "Kappa"),
                CommentSegment.Text("\uD83D\uDCAF"),
            ),
            split(text, EmoteRange("25", 1, 5)),
        )
    }

    @Test
    fun emoteCanCoverAnEmojiCodePoint() {
        val text = "\uD83D\uDE00hi"
        assertEquals(
            listOf(
                CommentSegment.Emote(id = "1", name = "\uD83D\uDE00"),
                CommentSegment.Text("hi"),
            ),
            split(text, EmoteRange("1", 0, 0)),
        )
    }

    @Test
    fun ignoresOutOfRangeRanges() {
        assertEquals(
            listOf(CommentSegment.Text("abcdef")),
            split(
                "abcdef",
                EmoteRange("1", -1, 2),
                EmoteRange("2", 0, 6),
                EmoteRange("3", 10, 12),
            ),
        )
    }

    @Test
    fun ignoresReverseRange() {
        assertEquals(
            listOf(CommentSegment.Text("abcdef")),
            split("abcdef", EmoteRange("1", 4, 2)),
        )
    }

    @Test
    fun ignoresOverlappingRangeAndTreatsItsRemainderAsText() {
        assertEquals(
            listOf(
                CommentSegment.Text("a"),
                CommentSegment.Emote(id = "1", name = "bcd"),
                CommentSegment.Text("ef"),
            ),
            split(
                "abcdef",
                EmoteRange("1", 1, 3),
                EmoteRange("2", 2, 4),
            ),
        )
    }

    @Test
    fun ignoresRangeStartingAtPreviousEnd() {
        assertEquals(
            listOf(
                CommentSegment.Emote(id = "1", name = "ab"),
                CommentSegment.Text("cdef"),
            ),
            split("abcdef", EmoteRange("1", 0, 1), EmoteRange("2", 1, 2)),
        )
    }

    @Test
    fun ignoresRangeBeforePreviousRange() {
        assertEquals(
            listOf(
                CommentSegment.Text("ab"),
                CommentSegment.Emote(id = "1", name = "cde"),
                CommentSegment.Text("f"),
            ),
            split("abcdef", EmoteRange("1", 2, 4), EmoteRange("0", 0, 0)),
        )
    }

    @Test
    fun emptyTextReturnsEmptyList() {
        assertTrue(split("").isEmpty())
        assertTrue(split("", EmoteRange("1", 0, 0)).isEmpty())
    }
}
