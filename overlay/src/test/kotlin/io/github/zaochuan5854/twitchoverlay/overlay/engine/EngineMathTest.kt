package io.github.zaochuan5854.twitchoverlay.overlay.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineMathTest {
    @Test
    fun spToPxMultipliesByDensity() {
        assertEquals(77f, EngineMath.spToPx(28f, 2.75f), 0f)
        assertEquals(28f, EngineMath.spToPx(28f, 1f), 0f)
    }

    @Test
    fun nanosToSecondsConvertsNanoseconds() {
        assertEquals(1.5, EngineMath.nanosToSeconds(1_500_000_000L), 0.0)
        assertEquals(0.0, EngineMath.nanosToSeconds(0L), 0.0)
    }

    @Test
    fun frameIntervalSubtractsOneMillisecondMargin() {
        assertEquals(15_666_666L, EngineMath.frameIntervalNanos(60))
        assertEquals(32_333_333L, EngineMath.frameIntervalNanos(30))
        assertEquals(10_111_111L, EngineMath.frameIntervalNanos(90))
        assertEquals(7_333_333L, EngineMath.frameIntervalNanos(120))
        assertEquals(16_666_666L, EngineMath.frameIntervalNanos(60, marginNanos = 0L))
    }

    @Test
    fun firstFrameIsAlwaysDrawn() {
        assertTrue(
            EngineMath.shouldDrawFrame(
                lastDrawnFrameTimeNanos = EngineMath.NO_PREVIOUS_FRAME_NANOS,
                frameTimeNanos = 0L,
                fps = 60,
            ),
        )
    }

    @Test
    fun framesFasterThanConfiguredFpsAreSkipped() {
        val last = 1_000_000_000L
        val interval = EngineMath.frameIntervalNanos(60)
        assertFalse(EngineMath.shouldDrawFrame(last, last + interval - 1, 60))
        assertTrue(EngineMath.shouldDrawFrame(last, last + interval, 60))
        assertTrue(EngineMath.shouldDrawFrame(last, last + interval + 1, 60))
    }

    @Test
    fun marginAllowsOneMillisecondJitter() {
        val last = 1_000_000_000L
        val exact = 1_000_000_000L / 60
        assertFalse(EngineMath.shouldDrawFrame(last, last + exact - 1_000_000 - 1, 60))
        assertTrue(EngineMath.shouldDrawFrame(last, last + exact - 1_000_000, 60))
    }

    @Test
    fun thirtyFpsDrawsEveryOtherSixtyHzVsync() {
        val vsync = 16_666_667L
        var lastDrawn = EngineMath.NO_PREVIOUS_FRAME_NANOS
        var drawnFrames = 0
        var t = 0L
        repeat(60) {
            if (EngineMath.shouldDrawFrame(lastDrawn, t, 30)) {
                lastDrawn = t
                drawnFrames++
            }
            t += vsync
        }
        assertEquals(30, drawnFrames)
    }

    @Test
    fun highRefreshRateIsThinnedToSixtyFps() {
        val vsync = 8_333_333L
        var lastDrawn = EngineMath.NO_PREVIOUS_FRAME_NANOS
        var drawnFrames = 0
        var t = 0L
        repeat(120) {
            if (EngineMath.shouldDrawFrame(lastDrawn, t, 60)) {
                lastDrawn = t
                drawnFrames++
            }
            t += vsync
        }
        assertEquals(60, drawnFrames)
    }
}
