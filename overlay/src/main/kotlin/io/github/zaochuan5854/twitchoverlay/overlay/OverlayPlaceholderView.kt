package io.github.zaochuan5854.twitchoverlay.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.TypedValue
import android.view.View

/**
 * 動作確認用の仮のオーバーレイ中身。
 *
 * 枠線と「overlay: <チャンネル名>」の文字を描くだけ。アニメーションや定期的な再描画はしない。
 */
internal class OverlayPlaceholderView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0, 200, 255)
        style = Paint.Style.STROKE
        strokeWidth = 4f * density
    }

    private val textOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            24f,
            resources.displayMetrics,
        )
        style = Paint.Style.STROKE
        strokeWidth = 4f * density
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = textOutlinePaint.textSize
        style = Paint.Style.FILL
    }

    var channelLogin: String = ""
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val inset = borderPaint.strokeWidth / 2f
        canvas.drawRect(inset, inset, width - inset, height - inset, borderPaint)

        val text = "overlay: $channelLogin"
        val margin = 16f * density
        val baseline = inset + textOutlinePaint.textSize + margin
        if (baseline < height) {
            canvas.drawText(text, margin, baseline, textOutlinePaint)
            canvas.drawText(text, margin, baseline, textPaint)
        }
    }
}
