package io.github.zaochuan5854.twitchoverlay.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HexColorTest {
    @Test
    fun parsesSixDigitsWithoutHash() {
        assertEquals(0xFFFFFF, parseHexColor("FFFFFF"))
        assertEquals(0x000000, parseHexColor("000000"))
        assertEquals(0x00FF80, parseHexColor("00ff80"))
    }

    @Test
    fun parsesSixDigitsWithLeadingHash() {
        assertEquals(0xFF0000, parseHexColor("#FF0000"))
        assertEquals(0x00FF80, parseHexColor("#00Ff80"))
    }

    @Test
    fun acceptsMixedCaseAndSurroundingWhitespace() {
        assertEquals(0xA1B2C3, parseHexColor("  #a1B2c3  "))
        assertEquals(0xABCDEF, parseHexColor("\tabcdef\n"))
    }

    @Test
    fun rejectsInvalidCharacters() {
        assertNull(parseHexColor("GGGGGG"))
        assertNull(parseHexColor("12345G"))
        assertNull(parseHexColor("FF FF FF"))
        assertNull(parseHexColor("0xFFFFFF"))
    }

    @Test
    fun rejectsWrongDigitCount() {
        assertNull(parseHexColor(""))
        assertNull(parseHexColor("#"))
        assertNull(parseHexColor("FFF"))
        assertNull(parseHexColor("FFFFFFF"))
        assertNull(parseHexColor("#FFFFFFF"))
        assertNull(parseHexColor("##FFFFFF"))
    }

    @Test
    fun formatsColorAsSixUppercaseHexDigits() {
        assertEquals("FFFFFF", formatHexColor(0xFFFFFF))
        assertEquals("000000", formatHexColor(0x000000))
        assertEquals("00FF80", formatHexColor(0x00FF80))
        assertEquals("ABCDEF", formatHexColor(0xFFABCDEF.toInt()))
    }
}
