package io.github.zaochuan5854.twitchoverlay.overlay.engine

/**
 * エンジンの純粋な計算。Android に依存しないので JVM の単体テストで検証できる。
 */
object EngineMath {
    /** 前回描いたフレームがないことを表す [shouldDrawFrame] の引数。 */
    const val NO_PREVIOUS_FRAME_NANOS: Long = Long.MIN_VALUE

    private const val NANOS_PER_SECOND: Long = 1_000_000_000L

    /**
     * fps の間引きで余裕として引く時間 (1ms)。
     * vsync の細かな揺らぎで 1 フレーム飛ばしてしまうのを防ぐ。
     */
    const val DEFAULT_FRAME_MARGIN_NANOS: Long = 1_000_000L

    /** 文字サイズ (sp) を px に換算する。 */
    fun spToPx(sp: Float, density: Float): Float = sp * density

    /** ナノ秒 (System.nanoTime / Choreographer.frameTimeNanos) を秒に換算する。 */
    fun nanosToSeconds(nanos: Long): Double = nanos / NANOS_PER_SECOND.toDouble()

    /**
     * 設定 fps で描くための最小間隔 (ナノ秒)。
     * `1e9 / fps` から [marginNanos] を引いた値。
     */
    fun frameIntervalNanos(fps: Int, marginNanos: Long = DEFAULT_FRAME_MARGIN_NANOS): Long {
        require(fps > 0) { "fps must be positive: $fps" }
        return (NANOS_PER_SECOND / fps - marginNanos).coerceAtLeast(0L)
    }

    /**
     * 今回の vsync [frameTimeNanos] で描くべきか。
     *
     * 前回描いた vsync [lastDrawnFrameTimeNanos] から設定 fps の間隔
     * (`1e9 / fps` から [marginNanos] を引いた値) 経っていなければ false。
     * まだ 1 フレームも描いていない ([NO_PREVIOUS_FRAME_NANOS]) ときは true。
     */
    fun shouldDrawFrame(
        lastDrawnFrameTimeNanos: Long,
        frameTimeNanos: Long,
        fps: Int,
        marginNanos: Long = DEFAULT_FRAME_MARGIN_NANOS,
    ): Boolean {
        if (lastDrawnFrameTimeNanos == NO_PREVIOUS_FRAME_NANOS) return true
        return frameTimeNanos - lastDrawnFrameTimeNanos >= frameIntervalNanos(fps, marginNanos)
    }
}
