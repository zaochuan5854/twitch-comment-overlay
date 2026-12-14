package io.github.zaochuan5854.twitchoverlay.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayPlaceholderTest {
    @Test
    fun describeReturnsModuleName() {
        assertEquals("overlay", OverlayPlaceholder().describe())
    }
}
