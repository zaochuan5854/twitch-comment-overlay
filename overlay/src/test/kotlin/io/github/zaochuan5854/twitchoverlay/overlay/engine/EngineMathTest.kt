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

    @Test
    fun vsyncPeriodIsInverseOfRefreshRate() {
        assertEquals(8_333_333L, EngineMath.vsyncPeriodNanos(120f))
        assertEquals(11_111_111L, EngineMath.vsyncPeriodNanos(90f))
        assertEquals(16_666_666L, EngineMath.vsyncPeriodNanos(60f))
        assertEquals(0L, EngineMath.vsyncPeriodNanos(0f))
        assertEquals(0L, EngineMath.vsyncPeriodNanos(-60f))
        assertEquals(0L, EngineMath.vsyncPeriodNanos(Float.NaN))
        assertEquals(0L, EngineMath.vsyncPeriodNanos(Float.POSITIVE_INFINITY))
    }

    @Test
    fun pacingIsOnlyNeededWhenFpsIsBelowRefreshRate() {
        val vsync120 = EngineMath.vsyncPeriodNanos(120f)
        assertTrue(EngineMath.canPaceFrames(30, vsync120))
        assertTrue(EngineMath.canPaceFrames(60, vsync120))
        assertTrue(EngineMath.canPaceFrames(90, vsync120))
        assertFalse(EngineMath.canPaceFrames(120, vsync120))

        val vsync60 = EngineMath.vsyncPeriodNanos(60f)
        assertTrue(EngineMath.canPaceFrames(30, vsync60))
        assertFalse(EngineMath.canPaceFrames(60, vsync60))
        assertFalse(EngineMath.canPaceFrames(120, vsync60))

        val vsync90 = EngineMath.vsyncPeriodNanos(90f)
        assertFalse(EngineMath.canPaceFrames(90, vsync90))
        assertTrue(EngineMath.canPaceFrames(60, vsync90))

        // リフレッシュレートが取れないときはペーシングしない (従来どおり毎 vsync)。
        assertFalse(EngineMath.canPaceFrames(60, 0L))
    }

    @Test
    fun pacingDelayWakesHalfVsyncBeforeTargetFrame() {
        val last = 1_000_000_000L
        val vsync = EngineMath.vsyncPeriodNanos(120f) // 8_333_333
        val now = last + 500_000L
        // 目標時刻 = last + 1e9/60 - vsync/2 = last + 12_500_000。now から 12_000_000 ns 後。
        assertEquals(12, EngineMath.framePacingDelayMillis(last, now, 60, vsync))
        // 1 ナノ秒でも遅い現在時刻なら切り捨てで 1ms 短くなる。
        assertEquals(11, EngineMath.framePacingDelayMillis(last, now + 1, 60, vsync))
    }

    @Test
    fun pacingDelayIsZeroWhenNoPacingOrAlreadyDue() {
        val last = 1_000_000_000L
        val vsync120 = EngineMath.vsyncPeriodNanos(120f)
        // まだ 1 フレームも描いていない
        assertEquals(
            0,
            EngineMath.framePacingDelayMillis(EngineMath.NO_PREVIOUS_FRAME_NANOS, last, 60, vsync120),
        )
        // fps ≥ リフレッシュレート (毎 vsync 描く)
        assertEquals(0, EngineMath.framePacingDelayMillis(last, last + 1_000_000L, 120, vsync120))
        // リフレッシュレート不明 (フォールバック)
        assertEquals(0, EngineMath.framePacingDelayMillis(last, last + 1_000_000L, 60, 0L))
        // 起きる予定時刻を過ぎている
        assertEquals(0, EngineMath.framePacingDelayMillis(last, last + 12_500_000L, 60, vsync120))
        assertEquals(0, EngineMath.framePacingDelayMillis(last, last + 20_000_000L, 60, vsync120))
    }

    /**
     * エンジンのフレームループを模擬する。各コールバックで [shouldDrawFrame] なら描き、
     * [framePacingDelayMillis] の遅延だけ寝てから次に来る vsync 境界でコールバックが来る。
     * 返り値は描いた vsync の番号 (0 始まり)。
     */
    private fun simulateDrawnVsyncIndices(
        fps: Int,
        refreshRateHz: Float,
        drawCostNanos: Long,
        vsyncCount: Int,
    ): List<Long> {
        val vsync = EngineMath.vsyncPeriodNanos(refreshRateHz)
        var lastDrawn = EngineMath.NO_PREVIOUS_FRAME_NANOS
        val drawn = mutableListOf<Long>()
        var index = 0L
        while (index < vsyncCount) {
            val frameTime = index * vsync
            if (EngineMath.shouldDrawFrame(lastDrawn, frameTime, fps)) {
                lastDrawn = frameTime
                drawn += index
            }
            val now = frameTime + drawCostNanos
            val delayMs = EngineMath.framePacingDelayMillis(lastDrawn, now, fps, vsync)
            val wakeAt = now + delayMs * 1_000_000L
            // vsync を要求してから次に返ってくる境界は wakeAt より後。
            index = wakeAt / vsync + 1
        }
        return drawn
    }

    @Test
    fun sixtyFpsOn120HzDrawsEverySecondVsync() {
        val drawn = simulateDrawnVsyncIndices(
            fps = 60,
            refreshRateHz = 120f,
            drawCostNanos = 500_000L,
            vsyncCount = 120,
        )
        // 0, 2, 4, ... の 60 回。3 vsync 空く箇所がない。
        assertEquals((0 until 120 step 2).map { it.toLong() }, drawn)
    }

    @Test
    fun thirtyFpsOn120HzDrawsEveryFourthVsync() {
        val drawn = simulateDrawnVsyncIndices(
            fps = 30,
            refreshRateHz = 120f,
            drawCostNanos = 500_000L,
            vsyncCount = 120,
        )
        assertEquals((0 until 120 step 4).map { it.toLong() }, drawn)
    }

    @Test
    fun heavyFrameStillDrawsEverySecondVsyncOn120Hz() {
        // 描画にほぼ目標間隔 (16.67ms) 近くかかり起きる余裕がない場合でも、狙いの vsync で描く。
        val drawn = simulateDrawnVsyncIndices(
            fps = 60,
            refreshRateHz = 120f,
            drawCostNanos = 12_000_000L,
            vsyncCount = 120,
        )
        assertEquals((0 until 120 step 2).map { it.toLong() }, drawn)
    }

    @Test
    fun fpsAtRefreshRateDrawsEveryVsyncWithoutPacing() {
        val drawn = simulateDrawnVsyncIndices(
            fps = 120,
            refreshRateHz = 120f,
            drawCostNanos = 500_000L,
            vsyncCount = 24,
        )
        assertEquals((0 until 24).map { it.toLong() }, drawn)
    }
}
