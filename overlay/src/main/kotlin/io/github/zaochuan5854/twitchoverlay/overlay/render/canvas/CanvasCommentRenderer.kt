package io.github.zaochuan5854.twitchoverlay.overlay.render.canvas

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import io.github.zaochuan5854.twitchoverlay.overlay.render.CommentMotion
import io.github.zaochuan5854.twitchoverlay.overlay.render.CommentRenderer
import io.github.zaochuan5854.twitchoverlay.overlay.render.RasterizedComment

/**
 * ハードウェアアクセラレーションの Canvas でコメントを描く [CommentRenderer] (比較用の基準)。
 *
 * スレッド:
 * - コンストラクタと [view] の参照はメインスレッド。
 * - それ以外のメソッドはエンジンスレッドから呼ばれる。
 * - [drawFrame] でエンジンスレッドが [CommentMotion] から現在の x を計算し、[FrameHandoff] で
 *   スロットと位置を UI スレッドへ渡す。UI スレッドの onDraw は textBitmap とエモート画像を描く。
 * - フレームの受け渡しは [FrameHandoff] 内のロックで保護し、描画そのものはロックの外で行う。
 *   毎フレームのオブジェクト確保をしない。
 */
class CanvasCommentRenderer(context: Context) : CommentRenderer {
    private class CanvasSlot(
        val comment: RasterizedComment,
        val motion: CommentMotion,
    )

    private val slotTable = SlotTable<CanvasSlot>(DEFAULT_CAPACITY)
    private val handoff = FrameHandoff(DEFAULT_CAPACITY)
    private val mainHandler = Handler(Looper.getMainLooper())

    // エンジンスレッド専用のアクティブスロット管理と、毎フレーム使う配列。
    private var activeSlots = IntArray(DEFAULT_CAPACITY)
    private var activeCount = 0
    private var slotActiveIndex = IntArray(DEFAULT_CAPACITY) { -1 }
    private var slotStartSec = DoubleArray(DEFAULT_CAPACITY)
    private var slotStartX = DoubleArray(DEFAULT_CAPACITY)
    private var slotSpeed = DoubleArray(DEFAULT_CAPACITY)
    private var slotY = FloatArray(DEFAULT_CAPACITY)
    private var frameSlots = IntArray(DEFAULT_CAPACITY)
    private var frameXs = FloatArray(DEFAULT_CAPACITY)
    private var frameYs = FloatArray(DEFAULT_CAPACITY)

    // onDraw で使う、メインスレッド専用の参照のコピー先と描画用の一時オブジェクト。
    private var drawSlotsData: Array<CanvasSlot?> = arrayOfNulls(DEFAULT_CAPACITY)
    private val emoteDstRect = RectF()
    private val emotePaint = Paint(Paint.FILTER_BITMAP_FLAG)

    @Volatile
    private var released = false

    private val commentView = CommentView(context)

    override val view: View
        get() = commentView

    override fun addComment(slot: Int, comment: RasterizedComment, motion: CommentMotion) {
        if (released) {
            comment.textBitmap?.recycle()
            return
        }
        if (slot < 0) {
            comment.textBitmap?.recycle()
            return
        }
        ensureSlotCapacity(slot)
        removeSlotInternal(slot)

        // GPU へのアップロードを先に走らせる。ハードウェア描画の RenderThread が参照している
        // 可能性があるため、参照を外しても recycle() はしない。
        comment.textBitmap?.prepareToDraw()
        val emotes = comment.emotes
        var i = 0
        while (i < emotes.size) {
            emotes[i].image.prepareToDraw()
            i++
        }

        slotTable.put(slot, CanvasSlot(comment, motion))
        slotStartSec[slot] = motion.startSec
        slotStartX[slot] = motion.startX
        slotSpeed[slot] = motion.speedPxPerSec
        slotY[slot] = motion.y

        val index = activeCount
        activeSlots[index] = slot
        slotActiveIndex[slot] = index
        activeCount = index + 1
    }

    override fun removeComment(slot: Int) {
        if (released) return
        removeSlotInternal(slot)
    }

    override fun drawFrame(frameTimeNanos: Long) {
        if (released) return
        val count = activeCount
        if (count <= 0) {
            if (handoff.publishEmpty()) {
                commentView.postInvalidateOnAnimation()
            }
            return
        }
        ensureFrameCapacity(count)
        val nowSec = frameTimeNanos / NANOS_PER_SECOND
        var i = 0
        while (i < count) {
            val slot = activeSlots[i]
            frameSlots[i] = slot
            frameXs[i] = (slotStartX[slot] - slotSpeed[slot] * (nowSec - slotStartSec[slot])).toFloat()
            frameYs[i] = slotY[slot]
            i++
        }
        if (handoff.publish(frameSlots, frameXs, frameYs, count)) {
            commentView.postInvalidateOnAnimation()
        }
    }

    override fun clear() {
        if (released) return
        slotTable.clear()
        activeCount = 0
        slotActiveIndex.fill(-1)
        if (handoff.publishEmpty()) {
            commentView.postInvalidateOnAnimation()
        }
    }

    override fun setFrameRate(fps: Float) {
        if (released) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            // API 35 未満ではウィンドウ側で設定する。
            return
        }
        mainHandler.post {
            if (!released && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                commentView.setRequestedFrameRate(fps)
            }
        }
    }

    override fun release() {
        if (released) return
        released = true
        mainHandler.removeCallbacksAndMessages(null)
        slotTable.clear()
        activeCount = 0
        // 画面が残っていれば次の onDraw で透明にする。
        commentView.postInvalidateOnAnimation()
    }

    private fun removeSlotInternal(slot: Int) {
        if (slot < 0) return
        slotTable.remove(slot)
        if (slot >= slotActiveIndex.size) return
        val index = slotActiveIndex[slot]
        if (index < 0) return
        val lastIndex = activeCount - 1
        val movedSlot = activeSlots[lastIndex]
        activeSlots[index] = movedSlot
        slotActiveIndex[movedSlot] = index
        slotActiveIndex[slot] = -1
        activeCount = lastIndex
    }

    private fun ensureSlotCapacity(slot: Int) {
        if (slot < slotStartSec.size) return
        var newSize = maxOf(16, slotStartSec.size * 2)
        while (newSize <= slot) newSize *= 2
        val oldSize = slotStartSec.size
        activeSlots = activeSlots.copyOf(newSize)
        slotStartSec = slotStartSec.copyOf(newSize)
        slotStartX = slotStartX.copyOf(newSize)
        slotSpeed = slotSpeed.copyOf(newSize)
        slotY = slotY.copyOf(newSize)
        val grownIndex = slotActiveIndex.copyOf(newSize)
        grownIndex.fill(-1, oldSize, newSize)
        slotActiveIndex = grownIndex
        frameSlots = frameSlots.copyOf(newSize)
        frameXs = frameXs.copyOf(newSize)
        frameYs = frameYs.copyOf(newSize)
    }

    private fun ensureFrameCapacity(count: Int) {
        if (count <= frameSlots.size) return
        var newSize = frameSlots.size * 2
        while (newSize < count) newSize *= 2
        frameSlots = frameSlots.copyOf(newSize)
        frameXs = frameXs.copyOf(newSize)
        frameYs = frameYs.copyOf(newSize)
        activeSlots = activeSlots.copyOf(newSize)
    }

    private fun drawComments(canvas: Canvas) {
        if (released) return
        val count = handoff.consume()
        if (count <= 0) return

        if (drawSlotsData.size < count) {
            drawSlotsData = arrayOfNulls(count)
        }
        slotTable.copyTo(handoff.slots, count, drawSlotsData)

        val viewWidth = commentView.width
        val viewHeight = commentView.height
        val xs = handoff.xs
        val ys = handoff.ys
        var i = 0
        while (i < count) {
            val slotData = drawSlotsData[i]
            if (slotData != null) {
                val comment = slotData.comment
                val x = xs[i]
                val y = ys[i]
                val width = comment.width.toFloat()
                val height = comment.height.toFloat()
                if (x < viewWidth && x + width > 0f && y < viewHeight && y + height > 0f) {
                    val textBitmap = comment.textBitmap
                    if (textBitmap != null) {
                        canvas.drawBitmap(textBitmap, x, y, null)
                    }
                    val emotes = comment.emotes
                    var e = 0
                    while (e < emotes.size) {
                        val placement = emotes[e]
                        emoteDstRect.set(
                            x + placement.x,
                            y + placement.y,
                            x + placement.x + placement.width,
                            y + placement.y + placement.height,
                        )
                        canvas.drawBitmap(placement.image, null, emoteDstRect, emotePaint)
                        e++
                    }
                }
                // 描き終えたら参照を外す (RenderThread は必要なら自前で保持する)。
                drawSlotsData[i] = null
            }
            i++
        }
    }

    private inner class CommentView(context: Context) : View(context) {
        override fun onDraw(canvas: Canvas) {
            drawComments(canvas)
        }
    }

    private companion object {
        const val NANOS_PER_SECOND: Double = 1_000_000_000.0
    }
}
