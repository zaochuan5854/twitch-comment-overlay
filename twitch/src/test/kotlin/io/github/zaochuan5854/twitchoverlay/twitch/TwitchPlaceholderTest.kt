package io.github.zaochuan5854.twitchoverlay.twitch

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TwitchPlaceholderTest {
    @Test
    fun describeReturnsModuleName() {
        assertEquals("twitch", TwitchPlaceholder().describe())
    }
}
