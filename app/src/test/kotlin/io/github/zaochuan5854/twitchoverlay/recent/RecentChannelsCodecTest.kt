package io.github.zaochuan5854.twitchoverlay.recent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentChannelsCodecTest {
    @Test
    fun roundTripsChannelsWithSpecialCharacters() {
        val channels = listOf(
            RecentChannel(
                login = "streamer_jp",
                displayName = "配信者|JP\n改行",
                profileImageUrl = "https://example.com/avatar.png?a=1&b=2",
            ),
            RecentChannel(
                login = "offline",
                displayName = "Offline",
                profileImageUrl = null,
            ),
        )

        val encoded = encodeRecentChannels(channels)

        assertEquals(channels, decodeRecentChannels(encoded))
    }

    @Test
    fun decodesEmptyStringAsEmptyList() {
        assertTrue(decodeRecentChannels("").isEmpty())
    }

    @Test
    fun skipsMalformedEntries() {
        val encoded = encodeRecentChannels(
            listOf(RecentChannel(login = "ok", displayName = "OK"))
        )
        val malformed = "$encoded\nbroken|entry"

        assertEquals(
            listOf(RecentChannel(login = "ok", displayName = "OK")),
            decodeRecentChannels(malformed),
        )
    }
}
