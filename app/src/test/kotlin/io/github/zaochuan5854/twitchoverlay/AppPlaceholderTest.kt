package io.github.zaochuan5854.twitchoverlay

import org.junit.Assert.assertEquals
import org.junit.Test

class AppPlaceholderTest {
    @Test
    fun describeReturnsModuleName() {
        assertEquals("app", AppPlaceholder().describe())
    }
}
