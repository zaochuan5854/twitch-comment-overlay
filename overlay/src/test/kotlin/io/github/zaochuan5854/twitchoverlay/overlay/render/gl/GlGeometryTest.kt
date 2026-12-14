package io.github.zaochuan5854.twitchoverlay.overlay.render.gl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlGeometryTest {
    @Test
    fun pixelXConvertsToClipX() {
        assertEquals(-1f, GlGeometry.pixelToClipX(0f, 1220), 0f)
        assertEquals(0f, GlGeometry.pixelToClipX(610f, 1220), 0f)
        assertEquals(1f, GlGeometry.pixelToClipX(1220f, 1220), 0f)
        assertEquals(-0.5f, GlGeometry.pixelToClipX(100f, 400), 0f)
    }

    @Test
    fun pixelYConvertsToClipYWithTopLeftOrigin() {
        assertEquals(1f, GlGeometry.pixelToClipY(0f, 2712), 0f)
        assertEquals(0f, GlGeometry.pixelToClipY(1356f, 2712), 0f)
        assertEquals(-1f, GlGeometry.pixelToClipY(2712f, 2712), 0f)
        assertEquals(0.5f, GlGeometry.pixelToClipY(100f, 400), 0f)
    }

    @Test
    fun nonPositiveViewSizeMapsToZero() {
        assertEquals(0f, GlGeometry.pixelToClipX(10f, 0), 0f)
        assertEquals(0f, GlGeometry.pixelToClipY(10f, 0), 0f)
        assertEquals(0f, GlGeometry.pixelToClipX(10f, -5), 0f)
        assertEquals(0f, GlGeometry.pixelToClipY(10f, -5), 0f)
    }

    @Test
    fun horizontalVisibilityMatchesViewportIntersection() {
        assertTrue(GlGeometry.isHorizontallyVisible(0f, 100f, 1220))
        assertTrue(GlGeometry.isHorizontallyVisible(1120f, 100f, 1220))
        assertTrue(GlGeometry.isHorizontallyVisible(-50f, 100f, 1220))
        assertTrue(GlGeometry.isHorizontallyVisible(1219f, 100f, 1220))
    }

    @Test
    fun offScreenCommentsAreNotVisible() {
        // x がビューの幅以上
        assertFalse(GlGeometry.isHorizontallyVisible(1220f, 100f, 1220))
        assertFalse(GlGeometry.isHorizontallyVisible(1300f, 100f, 1220))
        // x + 幅 <= 0
        assertFalse(GlGeometry.isHorizontallyVisible(-100f, 100f, 1220))
        assertFalse(GlGeometry.isHorizontallyVisible(-150f, 100f, 1220))
    }

    @Test
    fun zeroOrNegativeWidthIsNotVisible() {
        assertFalse(GlGeometry.isHorizontallyVisible(0f, 0f, 1220))
        assertFalse(GlGeometry.isHorizontallyVisible(0f, -10f, 1220))
    }
}
