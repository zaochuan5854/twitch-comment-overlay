package io.github.zaochuan5854.twitchoverlay.overlay.render.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SlotTableTest {
    @Test
    fun putGetRemove() {
        val table = SlotTable<String>(4)
        assertNull(table.put(2, "b"))
        assertEquals("b", table.get(2))
        assertNull(table.get(1))

        table.remove(2)
        assertNull(table.get(2))
        table.remove(2)
    }

    @Test
    fun putSameSlotReplacesAndReturnsPrevious() {
        val table = SlotTable<String>(4)
        assertNull(table.put(1, "old"))
        assertEquals("old", table.put(1, "new"))
        assertEquals("new", table.get(1))
    }

    @Test
    fun expandsWhenSlotExceedsCapacity() {
        val table = SlotTable<String>(2)
        table.put(0, "a")
        table.put(1, "b")

        assertNull(table.put(5, "f"))
        assertEquals("f", table.get(5))
        assertEquals("a", table.get(0))
        assertEquals("b", table.get(1))
        assertEquals(6, table.capacity)
        assertNull(table.get(4))
    }

    @Test
    fun outOfRangeAndNegativeSlotsAreSafe() {
        val table = SlotTable<String>(2)
        table.put(0, "a")
        assertEquals("a", table.get(0))
        assertNull(table.get(10))
        assertNull(table.get(-1))
        table.remove(10)
        table.remove(-1)
        assertEquals("a", table.get(0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun putRejectsNegativeSlot() {
        val table = SlotTable<String>(2)
        table.put(-1, "x")
    }

    @Test
    fun clearRemovesAllValues() {
        val table = SlotTable<String>(4)
        table.put(0, "a")
        table.put(3, "d")
        table.clear()
        assertNull(table.get(0))
        assertNull(table.get(3))
    }

    @Test
    fun copyToCopiesValuesBySlotAndNullsMissingEntries() {
        val table = SlotTable<String>(4)
        table.put(1, "one")
        table.put(3, "three")
        val out = arrayOfNulls<String>(4)

        table.copyTo(intArrayOf(3, 0, 1, 7), 4, out)

        assertEquals("three", out[0])
        assertNull(out[1])
        assertEquals("one", out[2])
        assertNull(out[3])
        // copy しても table の値は残る。
        assertEquals("one", table.get(1))
        assertEquals("three", table.get(3))
    }

    @Test
    fun copyToOnlyTouchesRequestedCount() {
        val table = SlotTable<String>(4)
        table.put(0, "zero")
        val out = arrayOfNulls<String>(4)
        out[2] = "keep"

        table.copyTo(intArrayOf(0, 1), 1, out)

        assertEquals("zero", out[0])
        assertNull(out[1])
        assertEquals("keep", out[2])
    }

    @Test(expected = IllegalArgumentException::class)
    fun constructorRejectsNonPositiveCapacity() {
        SlotTable<String>(0)
    }
}
