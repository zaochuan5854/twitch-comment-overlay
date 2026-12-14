package io.github.zaochuan5854.twitchoverlay.overlay.render.canvas

/** 最大同時表示数 (docs/DESIGN.md の初期値・上限は 300)。 */
internal const val DEFAULT_CAPACITY = 300

/**
 * エンジンスレッドから UI スレッドへ 1 フレーム分のコメント位置を受け渡す。
 *
 * - エンジンスレッドの [publish] / [publishEmpty] は最新フレームを pending 配列にコピーし、
 *   画面の再描画が必要かどうかを返す。呼び出し側は true のときだけ invalidate を要求する。
 * - UI スレッドの [consume] は pending を描画用配列にコピーする。描画そのものはロックの外で行う。
 * - 定常状態ではメモリ確保をしない。容量が足りないときだけ配列を拡張する。
 *
 * 空フレーム (`count == 0`) は、画面に内容がある (または初回) ときだけ 1 回再描画を要求し、
 * すでに空で描画済みなら再描画を要求しない。
 */
internal class FrameHandoff(initialCapacity: Int = DEFAULT_CAPACITY) {
    init {
        require(initialCapacity > 0) { "initialCapacity must be > 0: $initialCapacity" }
    }

    private val lock = Any()

    // エンジンスレッドが書き、UI スレッドが consume() で読む。lock で保護する。
    private var pendingSlots = IntArray(initialCapacity)
    private var pendingXs = FloatArray(initialCapacity)
    private var pendingYs = FloatArray(initialCapacity)
    private var pendingCount = 0
    private var pendingPresent = false
    private var uiHasContent = false
    private var initialBlankHandled = false

    // UI スレッドが consume() で書き、onDraw が読む。UI スレッドだけが触る。
    private var drawSlots = IntArray(initialCapacity)
    private var drawXs = FloatArray(initialCapacity)
    private var drawYs = FloatArray(initialCapacity)
    private var drawCount = 0

    /** consume() 後の描画用スロット配列。UI スレッドだけが読む。 */
    val slots: IntArray get() = drawSlots

    /** consume() 後の描画用 x 配列。UI スレッドだけが読む。 */
    val xs: FloatArray get() = drawXs

    /** consume() 後の描画用 y 配列。UI スレッドだけが読む。 */
    val ys: FloatArray get() = drawYs

    /** consume() 後の有効要素数。UI スレッドだけが読む。 */
    val count: Int get() = drawCount

    /**
     * エンジンスレッド: コメントのあるフレームを公開する。
     * 次の [consume] で最新のフレームが取得される。再描画は常に必要なので true を返す。
     */
    fun publish(
        slots: IntArray,
        xs: FloatArray,
        ys: FloatArray,
        count: Int,
    ): Boolean {
        require(count > 0) { "count must be > 0: $count" }
        require(count <= slots.size && count <= xs.size && count <= ys.size) {
            "count ($count) exceeds input array size"
        }
        synchronized(lock) {
            if (pendingSlots.size < count) {
                val newSize = maxOf(count, pendingSlots.size * 2)
                pendingSlots = IntArray(newSize)
                pendingXs = FloatArray(newSize)
                pendingYs = FloatArray(newSize)
            }
            System.arraycopy(slots, 0, pendingSlots, 0, count)
            System.arraycopy(xs, 0, pendingXs, 0, count)
            System.arraycopy(ys, 0, pendingYs, 0, count)
            pendingCount = count
            pendingPresent = true
            return true
        }
    }

    /**
     * エンジンスレッド: 空フレームを公開する。
     * 画面を透明にするための再描画が必要なら true を返す。
     * すでに空で描画済み、または空フレームの再描画が待っているなら false を返す。
     */
    fun publishEmpty(): Boolean {
        synchronized(lock) {
            if (pendingPresent) {
                if (pendingCount == 0) {
                    // 空フレームの再描画はすでに要求済み。
                    return false
                }
                // pending のコメントありフレームは、その再描画要求で空フレームとして描かれる。
                pendingCount = 0
                initialBlankHandled = true
                return false
            }
            if (uiHasContent) {
                pendingCount = 0
                pendingPresent = true
                initialBlankHandled = true
                return true
            }
            if (!initialBlankHandled) {
                // 初回の空フレームだけは 1 回描いて透明にする。
                pendingCount = 0
                pendingPresent = true
                initialBlankHandled = true
                return true
            }
            return false
        }
    }

    /**
     * UI スレッド: 最新フレームを描画用配列にコピーし、その要素数を返す。
     * 新しいフレームがなければ前回の内容 (初回は 0) をそのまま返す。
     */
    fun consume(): Int {
        synchronized(lock) {
            if (!pendingPresent) return drawCount
            val count = pendingCount
            if (drawSlots.size < count) {
                val newSize = maxOf(count, drawSlots.size * 2)
                drawSlots = IntArray(newSize)
                drawXs = FloatArray(newSize)
                drawYs = FloatArray(newSize)
            }
            if (count > 0) {
                System.arraycopy(pendingSlots, 0, drawSlots, 0, count)
                System.arraycopy(pendingXs, 0, drawXs, 0, count)
                System.arraycopy(pendingYs, 0, drawYs, 0, count)
            }
            drawCount = count
            pendingPresent = false
            uiHasContent = count > 0
            return count
        }
    }
}
