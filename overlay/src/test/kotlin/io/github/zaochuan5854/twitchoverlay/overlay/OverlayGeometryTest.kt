package io.github.zaochuan5854.twitchoverlay.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayGeometryTest {
    @Test
    fun fullDisplayAreaUsesWholeScreenHeight() {
        assertEquals(2712, OverlayGeometry.overlayHeightPx(2712, 100))
    }

    @Test
    fun halfDisplayAreaUsesHalfScreenHeight() {
        assertEquals(1356, OverlayGeometry.overlayHeightPx(2712, 50))
    }

    @Test
    fun roundsToNearestPixel() {
        assertEquals(895, OverlayGeometry.overlayHeightPx(2712, 33))
        assertEquals(610, OverlayGeometry.overlayHeightPx(1220, 50))
    }

    @Test
    fun clampsPercentToSupportedRange() {
        assertEquals(271, OverlayGeometry.overlayHeightPx(2712, 5))
        assertEquals(2712, OverlayGeometry.overlayHeightPx(2712, 150))
    }

    @Test
    fun nonPositiveScreenHeightReturnsZero() {
        assertEquals(0, OverlayGeometry.overlayHeightPx(0, 100))
        assertEquals(0, OverlayGeometry.overlayHeightPx(-100, 100))
    }
}
