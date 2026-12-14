package io.github.zaochuan5854.twitchoverlay.overlay.render.canvas

/**
 * スロット番号で添字付けする配列。エンジンスレッドが登録・削除し、UI スレッドがフレーム分をコピーして使う。
 *
 * スロット番号が現在の容量を超えたら配列を拡張する。定常状態ではメモリ確保をしない。
 */
internal class SlotTable<T : Any>(initialCapacity: Int = DEFAULT_CAPACITY) {
    init {
        require(initialCapacity > 0) { "initialCapacity must be > 0: $initialCapacity" }
    }

    private val lock = Any()

    @Suppress("UNCHECKED_CAST")
    private var values: Array<T?> = arrayOfNulls<Any?>(initialCapacity) as Array<T?>

    /**
     * [slot] に [value] を登録する。既存の値があれば置き換え、古い値を返す (なければ null)。
     * 古い値の解放 (recycle など) は呼び出し側の責任。
     */
    fun put(slot: Int, value: T): T? {
        require(slot >= 0) { "slot must be >= 0: $slot" }
        synchronized(lock) {
            if (slot >= values.size) {
                val newSize = maxOf(slot + 1, values.size * 2)
                @Suppress("UNCHECKED_CAST")
                val grown = arrayOfNulls<Any?>(newSize) as Array<T?>
                System.arraycopy(values, 0, grown, 0, values.size)
                values = grown
            }
            val previous = values[slot]
            values[slot] = value
            return previous
        }
    }

    /** [slot] の値を外す (null にする)。登録がなければ何もしない。 */
    fun remove(slot: Int) {
        if (slot < 0) return
        synchronized(lock) {
            if (slot < values.size) {
                values[slot] = null
            }
        }
    }

    /** [slot] の値を返す。範囲外や未登録なら null。 */
    fun get(slot: Int): T? {
        if (slot < 0) return null
        synchronized(lock) {
            return if (slot < values.size) values[slot] else null
        }
    }

    /** すべての値を外す。 */
    fun clear() {
        synchronized(lock) {
            values.fill(null)
        }
    }

    /**
     * [slots] の先頭 [count] 要素に対応する値を [out] の先頭 [count] 要素にコピーする。
     * 範囲外・未登録のスロットは null になる。
     */
    fun copyTo(slots: IntArray, count: Int, out: Array<T?>) {
        require(count >= 0 && count <= slots.size) { "invalid count: $count" }
        require(count <= out.size) { "out array too small: ${out.size} < $count" }
        synchronized(lock) {
            var i = 0
            while (i < count) {
                val slot = slots[i]
                out[i] = if (slot >= 0 && slot < values.size) values[slot] else null
                i++
            }
        }
    }

    /** 現在の配列容量 (テスト・確認用)。 */
    val capacity: Int
        get() = synchronized(lock) { values.size }
}
