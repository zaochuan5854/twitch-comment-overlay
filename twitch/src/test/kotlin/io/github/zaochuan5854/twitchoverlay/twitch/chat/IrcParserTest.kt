package io.github.zaochuan5854.twitchoverlay.twitch.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class IrcParserTest {

    @Test
    fun `parses a normal PRIVMSG with tags, prefix and trailing parameter`() {
        val line =
            "@badge-info=;badges=;color=#FF0000;emotes=25:0-4;id=abc-123;display-name=SomeUser " +
                ":someuser!someuser@someuser.tmi.twitch.tv PRIVMSG #mychannel :Kappa hello world"

        val message = IrcParser.parseLine(line)

        assertEquals(
            IrcMessage(
                tags = linkedMapOf(
                    "badge-info" to "",
                    "badges" to "",
                    "color" to "#FF0000",
                    "emotes" to "25:0-4",
                    "id" to "abc-123",
                    "display-name" to "SomeUser",
                ),
                prefix = "someuser!someuser@someuser.tmi.twitch.tv",
                command = "PRIVMSG",
                params = listOf("#mychannel", "Kappa hello world"),
            ),
            message,
        )

        val chatMessage = IrcParser.parseChatMessage(message!!)
        assertEquals(
            ChatMessage(
                id = "abc-123",
                text = "Kappa hello world",
                emotes = listOf(EmoteRange(id = "25", start = 0, endInclusive = 4)),
            ),
            chatMessage,
        )
    }

    @Test
    fun `unescapes IRCv3 tag values`() {
        val line =
            "@display-name=Hello\\sWorld\\:Test\\\\slash\\r\\n;flag;empty= " +
                ":tmi.twitch.tv PRIVMSG #channel :hi"

        val message = IrcParser.parseLine(line)!!

        assertEquals("Hello World;Test\\slash\r\n", message.tags["display-name"])
        assertEquals("", message.tags["flag"])
        assertEquals("", message.tags["empty"])
        assertEquals(listOf("#channel", "hi"), message.params)
    }

    @Test
    fun `parses multiple lines in one frame`() {
        val frame =
            "PING :tmi.twitch.tv\r\n" +
                "@id=1 :u!u@u.tmi.twitch.tv PRIVMSG #channel :first\r\n" +
                "\r\n" +
                "@id=2 :u!u@u.tmi.twitch.tv PRIVMSG #channel :second\r\n"

        val messages = IrcParser.parseFrame(frame)

        assertEquals(3, messages.size)
        assertEquals("PING", messages[0].command)
        assertEquals(listOf("tmi.twitch.tv"), messages[0].params)
        assertEquals("PRIVMSG", messages[1].command)
        assertEquals("first", messages[1].params.last())
        assertEquals("PRIVMSG", messages[2].command)
        assertEquals("second", messages[2].params.last())
    }

    @Test
    fun `parses emote ranges and sorts them by start position`() {
        val ranges = IrcParser.parseEmotes("25:12-16,0-4/1902:6-10")

        assertEquals(
            listOf(
                EmoteRange(id = "25", start = 0, endInclusive = 4),
                EmoteRange(id = "1902", start = 6, endInclusive = 10),
                EmoteRange(id = "25", start = 12, endInclusive = 16),
            ),
            ranges,
        )
    }

    @Test
    fun `emote positions are unicode code points when text contains a surrogate pair emoji`() {
        // コードポイント位置: 😀=0, space=1, Kappa=2..6, space=7, PogChamp=8..15, space=16, Kappa=17..21
        // Twitch の emotes タグがコードポイント単位であることは実データで確認済み (2026-12-15):
        // 本文 "😀 Kappa" に対して Twitch は `emotes=25:2-6` を送ってきた (UTF-16 単位なら 3-7 になる)。
        val text = "😀 Kappa PogChamp Kappa"
        val line =
            "@emotes=25:17-21/1902:8-15/25:2-6;id=emoji-msg " +
                ":u!u@u.tmi.twitch.tv PRIVMSG #channel :$text"

        val chatMessage = IrcParser.parseChatMessage(IrcParser.parseLine(line)!!)!!

        assertEquals(text, chatMessage.text)
        assertEquals(
            listOf(
                EmoteRange(id = "25", start = 2, endInclusive = 6),
                EmoteRange(id = "1902", start = 8, endInclusive = 15),
                EmoteRange(id = "25", start = 17, endInclusive = 21),
            ),
            chatMessage.emotes,
        )

        // 返されたコードポイント位置で実際に本文を切り出すとエモート名になる。
        val codePoints = text.codePoints().toArray()
        val extracted = chatMessage.emotes.map { range ->
            String(codePoints, range.start, range.endInclusive - range.start + 1)
        }
        assertEquals(listOf("Kappa", "PogChamp", "Kappa"), extracted)
    }

    @Test
    fun `extracts the body from a me message`() {
        val line =
            "@emotes=25:8-12;id=me-1 :u!u@u.tmi.twitch.tv PRIVMSG #channel :" +
                "\u0001ACTION Kappa waves\u0001"

        val chatMessage = IrcParser.parseChatMessage(IrcParser.parseLine(line)!!)!!

        assertEquals("me-1", chatMessage.id)
        assertEquals("Kappa waves", chatMessage.text)
        assertEquals(listOf(EmoteRange(id = "25", start = 0, endInclusive = 4)), chatMessage.emotes)
    }

    @Test
    fun `me message emote positions relative to the body are kept`() {
        val line =
            "@emotes=25:12-16;id=me-2 :u!u@u.tmi.twitch.tv PRIVMSG #channel :" +
                "\u0001ACTION hello world Kappa\u0001"

        val chatMessage = IrcParser.parseChatMessage(IrcParser.parseLine(line)!!)!!

        assertEquals("hello world Kappa", chatMessage.text)
        assertEquals(listOf(EmoteRange(id = "25", start = 12, endInclusive = 16)), chatMessage.emotes)
    }

    @Test
    fun `me message emotes that match neither convention are dropped`() {
        val line =
            "@emotes=25:2-3;id=me-3 :u!u@u.tmi.twitch.tv PRIVMSG #channel :" +
                "\u0001ACTION hello world\u0001"

        val chatMessage = IrcParser.parseChatMessage(IrcParser.parseLine(line)!!)!!

        assertEquals(emptyList<EmoteRange>(), chatMessage.emotes)
    }

    @Test
    fun `extracts the body from a me message without emotes`() {
        val line = ":u!u@u.tmi.twitch.tv PRIVMSG #channel :\u0001ACTION dances\u0001"

        val chatMessage = IrcParser.parseChatMessage(IrcParser.parseLine(line)!!)!!

        assertEquals("", chatMessage.id)
        assertEquals("dances", chatMessage.text)
        assertEquals(emptyList<EmoteRange>(), chatMessage.emotes)
    }

    @Test
    fun `parses a line without tags`() {
        val message = IrcParser.parseLine(":tmi.twitch.tv PRIVMSG #channel :no tags here")!!

        assertTrue(message.tags.isEmpty())
        assertEquals("tmi.twitch.tv", message.prefix)
        assertEquals("PRIVMSG", message.command)
        assertEquals(listOf("#channel", "no tags here"), message.params)
    }

    @Test
    fun `parses PING with and without prefix`() {
        val withPrefix = IrcParser.parseLine(":tmi.twitch.tv PING :tmi.twitch.tv")!!
        assertEquals("tmi.twitch.tv", withPrefix.prefix)
        assertEquals("PING", withPrefix.command)
        assertEquals(listOf("tmi.twitch.tv"), withPrefix.params)

        val withoutPrefix = IrcParser.parseLine("PING")!!
        assertNull(withoutPrefix.prefix)
        assertTrue(withoutPrefix.tags.isEmpty())
        assertEquals("PING", withoutPrefix.command)
        assertEquals(emptyList<String>(), withoutPrefix.params)
    }

    @Test
    fun `returns null for empty or non-message lines`() {
        assertNull(IrcParser.parseLine(""))
        assertNull(IrcParser.parseLine("@only-tags"))
        assertEquals(emptyList<IrcMessage>(), IrcParser.parseFrame(""))
    }

    @Test
    fun `emote tag captured from real Twitch IRC uses code points`() {
        // 2026-12-15 に実際の Twitch IRC で受信したタグと本文 (emotes 以外のタグは省略)。
        val line = "@emotes=25:2-6;id=captured :u!u@u.tmi.twitch.tv PRIVMSG #channel :😀 Kappa"

        val chatMessage = IrcParser.parseChatMessage(IrcParser.parseLine(line)!!)!!

        assertEquals(listOf(EmoteRange(id = "25", start = 2, endInclusive = 6)), chatMessage.emotes)
        val start = chatMessage.text.offsetByCodePoints(0, 2)
        val end = chatMessage.text.offsetByCodePoints(0, 7)
        assertEquals("Kappa", chatMessage.text.substring(start, end))
    }
}
