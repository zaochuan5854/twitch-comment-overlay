package io.github.zaochuan5854.twitchoverlay.danmaku

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DanmakuPlaceholderTest {
    @Test
    fun describeReturnsModuleName() {
        assertEquals("danmaku-core", DanmakuPlaceholder().describe())
    }
}
