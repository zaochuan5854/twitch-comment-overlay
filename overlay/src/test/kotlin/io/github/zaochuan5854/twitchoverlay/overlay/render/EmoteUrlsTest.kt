package io.github.zaochuan5854.twitchoverlay.overlay.render

import org.junit.Assert.assertEquals
import org.junit.Test

class EmoteUrlsTest {

    @Test
    fun buildsTwitchCdnUrlForEachScale() {
        assertEquals(
            "https://static-cdn.jtvnw.net/emoticons/v2/25/default/dark/1.0",
            EmoteUrls.url("25", EmoteScale.X1),
        )
        assertEquals(
            "https://static-cdn.jtvnw.net/emoticons/v2/1902/default/dark/2.0",
            EmoteUrls.url("1902", EmoteScale.X2),
        )
        assertEquals(
            "https://static-cdn.jtvnw.net/emoticons/v2/emotesv2_abc/default/dark/3.0",
            EmoteUrls.url("emotesv2_abc", EmoteScale.X3),
        )
    }

    @Test
    fun selectsSmallestScaleWhoseHeightIsAtLeastDrawHeight() {
        assertEquals(EmoteScale.X1, EmoteUrls.selectScale(1f))
        assertEquals(EmoteScale.X1, EmoteUrls.selectScale(28f))
        assertEquals(EmoteScale.X2, EmoteUrls.selectScale(28.1f))
        assertEquals(EmoteScale.X2, EmoteUrls.selectScale(56f))
        assertEquals(EmoteScale.X3, EmoteUrls.selectScale(56.1f))
        assertEquals(EmoteScale.X3, EmoteUrls.selectScale(112f))
        assertEquals(EmoteScale.X3, EmoteUrls.selectScale(300f))
    }
}
