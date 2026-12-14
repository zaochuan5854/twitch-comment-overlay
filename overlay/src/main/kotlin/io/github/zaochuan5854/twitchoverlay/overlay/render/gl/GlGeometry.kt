package io.github.zaochuan5854.twitchoverlay.overlay.render.gl

/**
 * OpenGL ES の座標変換と画面外判定。Android に依存しないので単体テストする。
 *
 * ウィンドウのピクセル座標は左上原点 (x は右方向、y は下方向)。
 * クリップ座標は左下原点で、x は [-1, 1]、y は [-1, 1] (上が +1)。
 */
internal object GlGeometry {
    /** ピクセル座標 x をクリップ座標の x に変換する。 */
    fun pixelToClipX(x: Float, viewWidth: Int): Float {
        if (viewWidth <= 0) return 0f
        return x / viewWidth * 2f - 1f
    }

    /** ピクセル座標 y (上端からの距離) をクリップ座標の y に変換する。 */
    fun pixelToClipY(y: Float, viewHeight: Int): Float {
        if (viewHeight <= 0) return 0f
        return 1f - y / viewHeight * 2f
    }

    /**
     * コメントが水平方向に画面内の一部でも重なるか。
     *
     * x がビューの幅以上、または x + 幅が 0 以下なら画面外で描かない。
     */
    fun isHorizontallyVisible(x: Float, width: Float, viewWidth: Int): Boolean {
        if (width <= 0f) return false
        return x < viewWidth.toFloat() && x + width > 0f
    }
}
