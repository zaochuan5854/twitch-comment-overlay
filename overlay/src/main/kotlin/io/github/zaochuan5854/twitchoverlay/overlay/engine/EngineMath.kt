package io.github.zaochuan5854.twitchoverlay.overlay.engine

/**
 * エンジンの純粋な計算。Android に依存しないので JVM の単体テストで検証できる。
 */
object EngineMath {
    /** 前回描いたフレームがないことを表す [shouldDrawFrame] の引数。 */
    const val NO_PREVIOUS_FRAME_NANOS: Long = Long.MIN_VALUE

    private const val NANOS_PER_SECOND: Long = 1_000_000_000L
    private const val NANOS_PER_MILLI: Long = 1_000_000L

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

    /**
     * 表示中ディスプレイのリフレッシュレート [refreshRateHz] から vsync の周期 (ナノ秒) を求める。
     * 0 以下や NaN・無限大など使えない値のときは 0 (不明) を返す。
     */
    fun vsyncPeriodNanos(refreshRateHz: Float): Long {
        if (!(refreshRateHz > 0f) || refreshRateHz.isInfinite()) return 0L
        val period = NANOS_PER_SECOND / refreshRateHz.toDouble()
        if (!period.isFinite()) return 0L
        return period.toLong().coerceAtLeast(1L)
    }

    /** 設定 fps [fps] で描くときの目標間隔 (`1e9 / fps`、ナノ秒)。 */
    fun targetIntervalNanos(fps: Int): Long {
        require(fps > 0) { "fps must be positive: $fps" }
        return NANOS_PER_SECOND / fps
    }

    /**
     * フレームを間引く (描かない vsync でエンジンスレッドを起こさない) 価値があるか。
     *
     * 目標間隔 (`1e9 / fps`) が vsync 周期より長い、つまり設定 fps が画面のリフレッシュレートより
     * 低いときに true。vsync 周期が不明 ([vsyncPeriodNanos] が 0) のときや、fps がリフレッシュレート
     * 以上 (毎 vsync 描く) のときは false。
     */
    fun canPaceFrames(fps: Int, vsyncPeriodNanos: Long): Boolean {
        if (vsyncPeriodNanos <= 0L) return false
        return targetIntervalNanos(fps) > vsyncPeriodNanos
    }

    /**
     * 次のフレームコールバックを遅らせる時間 (ミリ秒、切り捨て)。0 なら通常どおり次の vsync を待つ
     * ([android.view.Choreographer.postFrameCallback])。
     *
     * 最後に描いた vsync [lastDrawnFrameTimeNanos] から目標間隔 (`1e9 / fps`) だけ進んだ時刻の
     * vsync 周期の半分だけ手前まで寝る。手前で起きて次の vsync を要求するので、狙った vsync で
     * フレームコールバックが来る。
     * まだ 1 フレームも描いていない・間引きが不要 (fps ≥ リフレッシュレート)・既に起きる予定時刻を
     * 過ぎているときは 0。
     */
    fun framePacingDelayMillis(
        lastDrawnFrameTimeNanos: Long,
        nowNanos: Long,
        fps: Int,
        vsyncPeriodNanos: Long,
    ): Int {
        if (lastDrawnFrameTimeNanos == NO_PREVIOUS_FRAME_NANOS) return 0
        if (!canPaceFrames(fps, vsyncPeriodNanos)) return 0
        val wakeAtNanos =
            lastDrawnFrameTimeNanos + targetIntervalNanos(fps) - vsyncPeriodNanos / 2
        val delayNanos = wakeAtNanos - nowNanos
        if (delayNanos <= 0L) return 0
        return (delayNanos / NANOS_PER_MILLI).toInt()
    }
}
