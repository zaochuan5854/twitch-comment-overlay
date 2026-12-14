package io.github.zaochuan5854.twitchoverlay.overlay

import kotlin.math.roundToInt

/**
 * オーバーレイウィンドウの寸法計算 (Android に依存しない)。
 */
object OverlayGeometry {
    /**
     * 画面の高さ (px) と表示範囲 (%) から、オーバーレイウィンドウの高さ (px) を求める。
     *
     * 表示範囲は [OverlaySettings.DISPLAY_AREA_RANGE] に丸める。
     * 画面の高さが 0 以下のときは 0 を返す。
     */
    fun overlayHeightPx(screenHeightPx: Int, displayAreaPercent: Int): Int {
        if (screenHeightPx <= 0) return 0
        val percent = displayAreaPercent.coerceIn(OverlaySettings.DISPLAY_AREA_RANGE)
        return (screenHeightPx * percent / 100.0).roundToInt().coerceAtLeast(1)
    }
}
