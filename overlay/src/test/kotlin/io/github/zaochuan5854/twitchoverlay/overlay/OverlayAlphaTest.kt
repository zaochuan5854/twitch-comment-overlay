package io.github.zaochuan5854.twitchoverlay.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayAlphaTest {
    @Test
    fun fullOpacityUsesMaximumObscuringOpacity() {
        assertEquals(0.8f, overlayWindowAlpha(0.8f, 100), DELTA)
    }

    @Test
    fun opacityScalesMaximumObscuringOpacity() {
        assertEquals(0.4f, overlayWindowAlpha(0.8f, 50), DELTA)
        assertEquals(0.08f, overlayWindowAlpha(0.8f, 10), DELTA)
    }

    @Test
    fun clampsOpacityToSettingsRange() {
        assertEquals(0.08f, overlayWindowAlpha(0.8f, 0), DELTA)
        assertEquals(0.8f, overlayWindowAlpha(0.8f, 150), DELTA)
    }

    @Test
    fun clampsMaximumObscuringOpacityToUnitRange() {
        assertEquals(1f, overlayWindowAlpha(1.5f, 100), DELTA)
        assertEquals(0f, overlayWindowAlpha(-0.2f, 100), DELTA)
    }

    @Test
    fun usesProvidedMaximumObscuringOpacity() {
        assertEquals(0.6f, overlayWindowAlpha(1f, 60), DELTA)
        assertEquals(0.15f, overlayWindowAlpha(0.5f, 30), DELTA)
    }

    @Test
    fun accessibilityModeIgnoresObscuringCap() {
        assertEquals(1f, overlayWindowAlpha(0.8f, 100, accessibilityMode = true), DELTA)
        assertEquals(0.5f, overlayWindowAlpha(0.8f, 50, accessibilityMode = true), DELTA)
        assertEquals(0.1f, overlayWindowAlpha(0.8f, 10, accessibilityMode = true), DELTA)
    }

    @Test
    fun accessibilityModeStillClampsOpacityToSettingsRange() {
        assertEquals(0.1f, overlayWindowAlpha(0.8f, 0, accessibilityMode = true), DELTA)
        assertEquals(1f, overlayWindowAlpha(0.8f, 150, accessibilityMode = true), DELTA)
    }

    private companion object {
        const val DELTA = 1e-6f
    }
}
