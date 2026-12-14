package io.github.zaochuan5854.twitchoverlay.overlay.render.canvas

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import io.github.zaochuan5854.twitchoverlay.overlay.render.CommentRenderer
import io.github.zaochuan5854.twitchoverlay.overlay.render.FrameSnapshot

/**
 * ハードウェアアクセラレーションの Canvas でコメントを描く [CommentRenderer] (比較用の基準)。
 *
 * スレッド:
 * - コンストラクタと [view] の参照はメインスレッド。
 * - それ以外のメソッドはエンジンスレッドから呼ばれる。
 * - [FrameHandoff] と [SlotTable] の短いロックで、エンジンスレッドとメインスレッド (onDraw) の間を
 *   受け渡す。描画ループはロックを持たず、毎フレームのオブジェクト確保をしない。
 */
class CanvasCommentRenderer(context: Context) : CommentRenderer {
    private val slotTable = SlotTable<Bitmap>(DEFAULT_CAPACITY)
    private val handoff = FrameHandoff(DEFAULT_CAPACITY)
    private val mainHandler = Handler(Looper.getMainLooper())

    // onDraw で使う、メインスレッド専用のビットマップ参照のコピー先。
    private var drawBitmaps: Array<Bitmap?> = arrayOfNulls(DEFAULT_CAPACITY)

    @Volatile
    private var released = false

    private val commentView = CommentView(context)

    override val view: View
        get() = commentView

    override fun addComment(slot: Int, bitmap: Bitmap) {
        if (released) return
        // GPU へのアップロードを先に走らせる。ハードウェア描画の RenderThread が参照している
        // 可能性があるため、参照を外しても recycle() はしない。
        bitmap.prepareToDraw()
        slotTable.put(slot, bitmap)
    }

    override fun removeComment(slot: Int) {
        if (released) return
        slotTable.remove(slot)
    }

    override fun drawFrame(frame: FrameSnapshot) {
        if (released) return
        val count = frame.count
        val shouldInvalidate = if (count <= 0) {
            handoff.publishEmpty()
        } else {
            handoff.publish(frame.slots, frame.xs, frame.ys, count)
        }
        if (shouldInvalidate) {
            commentView.postInvalidateOnAnimation()
        }
    }

    override fun clear() {
        if (released) return
        slotTable.clear()
        if (handoff.publishEmpty()) {
            commentView.postInvalidateOnAnimation()
        }
    }

    override fun setFrameRate(fps: Int) {
        if (released) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            // API 35 未満ではウィンドウ側で設定する。
            return
        }
        mainHandler.post {
            if (!released && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                commentView.setRequestedFrameRate(fps.toFloat())
            }
        }
    }

    override fun release() {
        if (released) return
        released = true
        mainHandler.removeCallbacksAndMessages(null)
        slotTable.clear()
        // 画面が残っていれば次の onDraw で透明にする。
        commentView.postInvalidateOnAnimation()
    }

    private fun drawComments(canvas: Canvas) {
        if (released) return
        val count = handoff.consume()
        if (count <= 0) return

        if (drawBitmaps.size < count) {
            drawBitmaps = arrayOfNulls(count)
        }
        slotTable.copyTo(handoff.slots, count, drawBitmaps)

        val viewWidth = commentView.width
        val viewHeight = commentView.height
        val xs = handoff.xs
        val ys = handoff.ys
        var i = 0
        while (i < count) {
            val bitmap = drawBitmaps[i]
            if (bitmap != null) {
                val x = xs[i]
                val y = ys[i]
                if (x < viewWidth && x + bitmap.width > 0f &&
                    y < viewHeight && y + bitmap.height > 0f
                ) {
                    canvas.drawBitmap(bitmap, x, y, null)
                }
                // 描き終えたら参照を外す (RenderThread は必要なら自前で保持する)。
                drawBitmaps[i] = null
            }
            i++
        }
    }

    private inner class CommentView(context: Context) : View(context) {
        override fun onDraw(canvas: Canvas) {
            drawComments(canvas)
        }
    }
}
