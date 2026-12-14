package io.github.zaochuan5854.twitchoverlay.overlay.render.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameHandoffTest {
    @Test
    fun initialConsumeIsEmpty() {
        val handoff = FrameHandoff(4)
        assertEquals(0, handoff.consume())
        assertEquals(0, handoff.count)
    }

    @Test
    fun publishCopiesFrameAndConsumeReturnsIt() {
        val handoff = FrameHandoff(4)
        val slots = intArrayOf(3, 7)
        val xs = floatArrayOf(10f, 20f)
        val ys = floatArrayOf(30f, 40f)

        assertTrue(handoff.publish(slots, xs, ys, 2))
        assertEquals(0, handoff.count)

        assertEquals(2, handoff.consume())
        assertEquals(2, handoff.count)
        assertEquals(3, handoff.slots[0])
        assertEquals(7, handoff.slots[1])
        assertEquals(10f, handoff.xs[0])
        assertEquals(20f, handoff.xs[1])
        assertEquals(30f, handoff.ys[0])
        assertEquals(40f, handoff.ys[1])
    }

    @Test
    fun secondConsumeWithoutPublishReusesLastFrame() {
        val handoff = FrameHandoff(4)
        handoff.publish(intArrayOf(1), floatArrayOf(5f), floatArrayOf(6f), 1)
        assertEquals(1, handoff.consume())
        assertEquals(1, handoff.consume())
        assertEquals(1, handoff.slots[0])
        assertEquals(5f, handoff.xs[0])
        assertEquals(6f, handoff.ys[0])
    }

    @Test
    fun latestPublishedFrameWinsBeforeConsume() {
        val handoff = FrameHandoff(4)
        handoff.publish(intArrayOf(1, 2), floatArrayOf(1f, 2f), floatArrayOf(3f, 4f), 2)
        handoff.publish(intArrayOf(9), floatArrayOf(90f), floatArrayOf(91f), 1)

        assertEquals(1, handoff.consume())
        assertEquals(9, handoff.slots[0])
        assertEquals(90f, handoff.xs[0])
        assertEquals(91f, handoff.ys[0])
    }

    @Test
    fun publishCopiesInputArrays() {
        val handoff = FrameHandoff(4)
        val slots = intArrayOf(1, 2)
        val xs = floatArrayOf(1f, 2f)
        val ys = floatArrayOf(3f, 4f)
        handoff.publish(slots, xs, ys, 2)

        slots[0] = 99
        xs[0] = 99f
        ys[0] = 99f

        assertEquals(2, handoff.consume())
        assertEquals(1, handoff.slots[0])
        assertEquals(1f, handoff.xs[0])
        assertEquals(3f, handoff.ys[0])
    }

    @Test
    fun drawnSnapshotStaysStableUntilNextConsume() {
        val handoff = FrameHandoff(4)
        handoff.publish(intArrayOf(1), floatArrayOf(1f), floatArrayOf(2f), 1)
        assertEquals(1, handoff.consume())

        handoff.publish(intArrayOf(2), floatArrayOf(3f), floatArrayOf(4f), 1)
        assertEquals(1, handoff.count)
        assertEquals(1, handoff.slots[0])
        assertEquals(1f, handoff.xs[0])
        assertEquals(2f, handoff.ys[0])

        assertEquals(1, handoff.consume())
        assertEquals(2, handoff.slots[0])
        assertEquals(3f, handoff.xs[0])
        assertEquals(4f, handoff.ys[0])
    }

    @Test
    fun initialEmptyFrameRequestsRedrawOnlyOnce() {
        val handoff = FrameHandoff(4)
        assertTrue(handoff.publishEmpty())
        assertFalse(handoff.publishEmpty())
        assertEquals(0, handoff.consume())
        assertFalse(handoff.publishEmpty())
        assertEquals(0, handoff.consume())
    }

    @Test
    fun emptyFrameAfterDrawnContentRequestsRedrawOnlyOnce() {
        val handoff = FrameHandoff(4)
        handoff.publish(intArrayOf(1), floatArrayOf(1f), floatArrayOf(1f), 1)
        assertEquals(1, handoff.consume())

        assertTrue(handoff.publishEmpty())
        assertFalse(handoff.publishEmpty())
        assertFalse(handoff.publishEmpty())
        assertEquals(0, handoff.consume())
        assertFalse(handoff.publishEmpty())
    }

    @Test
    fun emptyFrameReplacingPendingContentUsesAlreadyRequestedRedraw() {
        val handoff = FrameHandoff(4)
        assertTrue(handoff.publish(intArrayOf(1), floatArrayOf(1f), floatArrayOf(1f), 1))
        // publish の再描画要求がまだ処理されていないので、空フレームを重ねても追加要求は要らない。
        assertFalse(handoff.publishEmpty())
        assertEquals(0, handoff.consume())
        assertFalse(handoff.publishEmpty())
    }

    @Test
    fun contentReplacingPendingEmptyFrameIsDrawn() {
        val handoff = FrameHandoff(4)
        assertTrue(handoff.publishEmpty())
        assertTrue(handoff.publish(intArrayOf(4), floatArrayOf(5f), floatArrayOf(6f), 1))
        assertEquals(1, handoff.consume())
        assertEquals(4, handoff.slots[0])
        assertEquals(5f, handoff.xs[0])
        assertEquals(6f, handoff.ys[0])
        assertTrue(handoff.publishEmpty())
        assertEquals(0, handoff.consume())
    }

    @Test
    fun contentAfterClearPublishesAgain() {
        val handoff = FrameHandoff(4)
        assertTrue(handoff.publishEmpty())
        assertEquals(0, handoff.consume())

        assertTrue(handoff.publish(intArrayOf(5), floatArrayOf(1f), floatArrayOf(2f), 1))
        assertEquals(1, handoff.consume())
        assertEquals(5, handoff.slots[0])

        assertTrue(handoff.publishEmpty())
        assertEquals(0, handoff.consume())
        assertFalse(handoff.publishEmpty())
    }

    @Test
    fun contentAfterEmptyTransitionPublishesAgain() {
        val handoff = FrameHandoff(4)
        handoff.publish(intArrayOf(1), floatArrayOf(1f), floatArrayOf(1f), 1)
        handoff.consume()
        assertTrue(handoff.publishEmpty())
        assertEquals(0, handoff.consume())
        assertFalse(handoff.publishEmpty())

        assertTrue(handoff.publish(intArrayOf(2), floatArrayOf(2f), floatArrayOf(2f), 1))
        assertEquals(1, handoff.consume())
        assertEquals(2, handoff.slots[0])
        assertTrue(handoff.publishEmpty())
        assertEquals(0, handoff.consume())
        assertFalse(handoff.publishEmpty())
    }

    @Test
    fun expandsCapacityForLargeFrame() {
        val handoff = FrameHandoff(2)
        val count = 5
        val slots = IntArray(count) { it + 10 }
        val xs = FloatArray(count) { it.toFloat() }
        val ys = FloatArray(count) { it + 100f }

        assertTrue(handoff.publish(slots, xs, ys, count))
        assertEquals(count, handoff.consume())
        for (i in 0 until count) {
            assertEquals(i + 10, handoff.slots[i])
            assertEquals(i.toFloat(), handoff.xs[i])
            assertEquals(i + 100f, handoff.ys[i])
        }

        // 拡張後も続けて使える。
        assertTrue(handoff.publish(intArrayOf(1), floatArrayOf(1f), floatArrayOf(1f), 1))
        assertEquals(1, handoff.consume())
    }

    @Test(expected = IllegalArgumentException::class)
    fun publishRejectsNonPositiveCount() {
        val handoff = FrameHandoff(4)
        handoff.publish(IntArray(4), FloatArray(4), FloatArray(4), 0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun publishRejectsCountLargerThanInputArrays() {
        val handoff = FrameHandoff(4)
        handoff.publish(IntArray(1), FloatArray(1), FloatArray(1), 2)
    }

    @Test(expected = IllegalArgumentException::class)
    fun constructorRejectsNonPositiveCapacity() {
        FrameHandoff(0)
    }
}
