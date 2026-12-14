package io.github.zaochuan5854.twitchoverlay.overlay.render

import android.graphics.Bitmap
import android.view.View

/**
 * 1 フレーム分のコメント位置。エンジンが 1 つを使い回す。
 *
 * [CommentRenderer.drawFrame] の呼び出し中だけ有効。描画を別スレッドで行う実装は、呼び出し中に中身をコピーすること。
 * 定常状態でメモリ確保をしないよう、配列は最大同時表示数で確保しておく。
 */
class FrameSnapshot(capacity: Int) {
    /** スロット番号 ([CommentRenderer.addComment] の slot)。 */
    val slots = IntArray(capacity)
    /** コメント左端の x (px、ウィンドウ座標)。 */
    val xs = FloatArray(capacity)
    /** コメント上端の y (px、ウィンドウ座標)。 */
    val ys = FloatArray(capacity)
    /** 有効な要素数。0 なら何も描かない (透明にする)。 */
    var count: Int = 0
    /** このフレームの vsync 時刻 (Choreographer の frameTimeNanos)。 */
    var frameTimeNanos: Long = 0L

    val capacity: Int get() = slots.size
}

/**
 * ビットマップ化済みのコメントを、指定された位置に描く。
 *
 * 実装は 2 つ: OpenGL ES (本命) と Canvas (比較用)。docs/DESIGN.md 7 章「描画方式」。
 *
 * スレッド:
 * - インスタンスの生成と [view] の参照はメインスレッド。
 * - それ以外のメソッドはすべて **エンジンスレッド** (Looper を持つ単一のスレッド。Choreographer のコールバックもこのスレッドで来る) から呼ばれる。
 * - 実装が内部で別スレッド (例: Canvas 版の UI スレッド) を使う場合の同期は実装の責任。
 */
interface CommentRenderer {
    /** オーバーレイウィンドウに入れる View。幅と高さはウィンドウいっぱい。背景は透明。 */
    val view: View

    /**
     * コメントを登録する。[bitmap] の所有権は renderer に移る (不要になったら renderer が recycle してよい)。
     * 同じ [slot] に既に登録があれば、古い方を解放して置き換える。
     * 次の [drawFrame] から描画対象になる。
     */
    fun addComment(slot: Int, bitmap: Bitmap)

    /** コメントを解放する。登録がなければ何もしない。 */
    fun removeComment(slot: Int)

    /**
     * 1 フレームを描く。[frame] の各要素の slot のビットマップを (x, y) に等倍で描く。
     * `frame.count == 0` なら画面を透明にする (エンジンはその後ループを止める)。
     */
    fun drawFrame(frame: FrameSnapshot)

    /** すべてのコメントを解放し、画面を透明にする。 */
    fun clear()

    /** 描画の上限 fps を OS に伝える (30 / 60 / 90 / 120)。間引き自体はエンジンが行う。 */
    fun setFrameRate(fps: Int)

    /** すべてのリソースを解放する。以後どのメソッドも呼ばれない。 */
    fun release()
}

/** 描画方式。消費電力の比較のため切り替え可能にする。 */
enum class RendererKind { GL, CANVAS }
