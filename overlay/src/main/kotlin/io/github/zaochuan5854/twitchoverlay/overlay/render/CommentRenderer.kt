package io.github.zaochuan5854.twitchoverlay.overlay.render

import android.view.View

/**
 * コメント 1 件の動き。配置計算 (danmaku-core) が決めた値をそのまま渡す。
 *
 * 時刻 t (秒) での左端は `x(t) = startX − speedPxPerSec × (t − startSec)`、上端は [y]。
 * 時刻は `System.nanoTime()` (= Choreographer の frameTimeNanos と同じ時計) を秒にしたもの。
 * renderer は毎フレームこの式で x を自分で計算する (エンジンはフレームごとの位置を渡さない)。
 */
class CommentMotion(
    val startSec: Double,
    val startX: Double,
    val speedPxPerSec: Double,
    val y: Float,
)

/**
 * ビットマップ化済みのコメントを、[CommentMotion] に従って動かしながら描く。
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
     * コメントを登録する。次の [drawFrame] から描画対象になる。
     * - [RasterizedComment.textBitmap] の所有権は renderer に移る (不要になったら recycle してよい)。
     * - [EmotePlacement.image] は共有なので recycle も変更もしない。参照を持ち続けるのはよい。
     * - 同じ [slot] に既に登録があれば、古い方を解放して置き換える。
     */
    fun addComment(slot: Int, comment: RasterizedComment, motion: CommentMotion)

    /** コメントを解放する。登録がなければ何もしない。 */
    fun removeComment(slot: Int)

    /**
     * 時刻 [frameTimeNanos] の 1 フレームを描く。登録中のすべてのコメントを [CommentMotion] の式の位置に描く。
     * 登録が 0 件なら画面を透明にする (エンジンはその後ループを止める)。
     */
    fun drawFrame(frameTimeNanos: Long)

    /** すべてのコメントを解放し、画面を透明にする。 */
    fun clear()

    /**
     * 描画の上限 fps を OS に伝える (解決後の fps。画面のリフレッシュレートを整数で割った値で、
     * 82.5 のように非整数になることもある)。間引き自体はエンジンが行う。
     */
    fun setFrameRate(fps: Float)

    /** すべてのリソースを解放する。以後どのメソッドも呼ばれない。 */
    fun release()
}

/** 描画方式。消費電力の比較のため切り替え可能にする。 */
enum class RendererKind { GL, CANVAS }
