package io.github.zaochuan5854.twitchoverlay.overlay.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import io.github.zaochuan5854.twitchoverlay.twitch.chat.ChatMessage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import java.io.File
import kotlin.math.ceil
import kotlin.math.floor

/**
 * [CommentRasterizer] の標準実装。docs/DESIGN.md 7 章「コメントのビットマップ化」。
 *
 * - 1 行。文字は太字、縁取り ([Paint.Style.STROKE]、太さは文字サイズの 1/8、[Paint.Join.ROUND]) を
 *   描いてから塗りを重ねる。
 * - エモートは文字の高さ (文字サイズの 1.2 倍) に合わせて縦横比を保って行の中央に描く。縁取りはしない。
 * - エモート画像は [httpClient] で取得し、メモリと `context.cacheDir/emotes/` にキャッシュする。
 *   取得は最大 300ms 待ち、間に合わなければエモート名を文字として描く (取得は裏で続ける)。
 *   [CommentStyle.showEmotes] が false なら取得しない。
 * - 幅の上限は [MAX_BITMAP_WIDTH] px。超える場合は末尾を切り詰めて「…」を付ける。
 * - 返すビットマップは [Bitmap.Config.ARGB_8888] の通常の (HARDWARE ではない) ビットマップ。
 * - 本文が空白だけなら null。
 *
 * スレッド:
 * - **同時に複数回呼ばれない前提** (ラスタライズ用の 1 本のワーカースレッドから順に呼ぶ)。
 *   [Paint]、[Canvas]、レイアウト用のバッファを使い回すため、複数スレッドから同時に
 *   [rasterize] を呼んではならない。
 * - エモートの取得待ちで suspend するが、その間も他スレッドから同時に呼ばれてよいわけではない。
 *
 * @param context `context.cacheDir/emotes/` をディスクキャッシュに使う。
 * @param httpClient アプリ全体で共有する OkHttp クライアント。自分では作らない。
 */
class DefaultCommentRasterizer(
    context: Context,
    httpClient: OkHttpClient,
) : CommentRasterizer {
    private val emoteStore = EmoteImageStore(
        diskCacheDir = File(context.cacheDir, EMOTE_CACHE_DIR_NAME),
        httpClient = httpClient,
    )

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val emotePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fontMetrics = Paint.FontMetrics()
    private val dstRect = RectF()
    private val canvas = Canvas()

    private val items = ArrayList<LayoutItem>()
    private var itemCount = 0

    override suspend fun rasterize(message: ChatMessage, style: CommentStyle): Bitmap? {
        val textSize = style.textSizePx
        if (message.text.isBlank() || !textSize.isFinite() || textSize <= 0f) return null

        try {
            return rasterizeInternal(message, style)
        } finally {
            resetItems()
            canvas.setBitmap(null)
        }
    }

    private suspend fun rasterizeInternal(message: ChatMessage, style: CommentStyle): Bitmap? {
        val textSize = style.textSizePx
        val outlineWidth = textSize * OUTLINE_WIDTH_RATIO
        val padding = outlineWidth

        fillPaint.textSize = textSize
        fillPaint.color = style.textColorArgb
        strokePaint.textSize = textSize
        strokePaint.color = style.outlineColorArgb
        strokePaint.strokeWidth = outlineWidth
        fillPaint.getFontMetrics(fontMetrics)
        val textHeight = fontMetrics.descent - fontMetrics.ascent
        val emoteHeight = textSize * EMOTE_HEIGHT_RATIO
        val lineHeight = maxOf(textHeight, emoteHeight)

        val segments = splitComment(message)
        val emoteScale = EmoteUrls.selectScale(emoteHeight)
        val emoteBitmaps = if (style.showEmotes) {
            loadEmoteBitmaps(segments, emoteScale)
        } else {
            emptyMap()
        }

        clearItemCount()
        var totalWidth = 0f
        for (segment in segments) {
            when (segment) {
                is CommentSegment.Text -> {
                    val width = fillPaint.measureText(segment.text)
                    addItem(text = segment.text, bitmap = null, width = width)
                    totalWidth += width
                }

                is CommentSegment.Emote -> {
                    val bitmap = emoteBitmaps[segment.id]
                    if (style.showEmotes && bitmap != null && bitmap.height > 0) {
                        val width = emoteHeight * (bitmap.width.toFloat() / bitmap.height.toFloat())
                        addItem(text = null, bitmap = bitmap, width = width)
                        totalWidth += width
                    } else {
                        val width = fillPaint.measureText(segment.name)
                        addItem(text = segment.name, bitmap = null, width = width)
                        totalWidth += width
                    }
                }
            }
        }
        if (itemCount == 0) return null

        val maxContentWidth = floor(MAX_BITMAP_WIDTH - 2f * padding)
        if (totalWidth > maxContentWidth) {
            totalWidth = truncateToWidth(maxContentWidth)
        }

        val bitmapWidth = ceil(totalWidth + 2f * padding).toInt().coerceIn(1, MAX_BITMAP_WIDTH)
        val bitmapHeight = ceil(lineHeight + 2f * padding).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
        canvas.setBitmap(bitmap)

        val baseline = padding + (lineHeight - textHeight) / 2f - fontMetrics.ascent
        val emoteTop = padding + (lineHeight - emoteHeight) / 2f

        // まずすべての文字の縁取りを描く。
        var x = padding
        for (i in 0 until itemCount) {
            val item = items[i]
            val text = item.text
            if (text != null) {
                canvas.drawText(text, x, baseline, strokePaint)
            }
            x += item.width
        }
        // 塗りとエモートを重ねる。
        x = padding
        for (i in 0 until itemCount) {
            val item = items[i]
            val text = item.text
            if (text != null) {
                canvas.drawText(text, x, baseline, fillPaint)
            } else {
                val emoteBitmap = item.bitmap
                if (emoteBitmap != null) {
                    dstRect.set(x, emoteTop, x + item.width, emoteTop + emoteHeight)
                    canvas.drawBitmap(emoteBitmap, null, dstRect, emotePaint)
                }
            }
            x += item.width
        }
        return bitmap
    }

    private suspend fun loadEmoteBitmaps(
        segments: List<CommentSegment>,
        scale: EmoteScale,
    ): Map<String, Bitmap> {
        val ids = LinkedHashSet<String>()
        for (segment in segments) {
            if (segment is CommentSegment.Emote) {
                ids.add(segment.id)
            }
        }
        if (ids.isEmpty()) return emptyMap()

        return coroutineScope {
            val idsList = ids.toList()
            val bitmaps = idsList.map { id ->
                async { emoteStore.getBitmap(id, scale, EMOTE_FETCH_TIMEOUT_MS) }
            }.awaitAll()
            val result = HashMap<String, Bitmap>()
            for (i in idsList.indices) {
                bitmaps[i]?.let { result[idsList[i]] = it }
            }
            result
        }
    }

    /**
     * 幅が上限を超えているとき、末尾を切り詰めて「…」を付ける。
     * 戻り値は切り詰め後の内容幅。
     */
    private fun truncateToWidth(maxContentWidth: Float): Float {
        val ellipsisWidth = fillPaint.measureText(ELLIPSIS)
        val available = maxContentWidth - ellipsisWidth
        var used = 0f
        var kept = 0
        var partialText: String? = null
        var partialWidth = 0f

        for (i in 0 until itemCount) {
            val item = items[i]
            if (used + item.width <= available + WIDTH_EPSILON) {
                used += item.width
                kept++
                continue
            }
            val text = item.text
            if (text != null) {
                val prefixEnd = maxFittingPrefixEnd(text, available - used)
                if (prefixEnd > 0) {
                    val prefix = text.substring(0, prefixEnd)
                    partialText = prefix
                    partialWidth = fillPaint.measureText(prefix)
                }
            }
            break
        }

        var outCount = kept
        if (partialText != null) {
            setItem(outCount, text = partialText, bitmap = null, width = partialWidth)
            outCount++
            used += partialWidth
        }
        setItem(outCount, text = ELLIPSIS, bitmap = null, width = ellipsisWidth)
        outCount++
        used += ellipsisWidth
        itemCount = outCount
        return used
    }

    /** [text] の先頭から [maxWidth] に収まる最大のコードポイント単位のプレフィックスの UTF-16 終了位置。 */
    private fun maxFittingPrefixEnd(text: String, maxWidth: Float): Int {
        if (maxWidth <= 0f) return 0
        val codePointCount = text.codePointCount(0, text.length)
        var low = 0
        var high = codePointCount
        while (low < high) {
            val mid = (low + high + 1) ushr 1
            val endUtf16 = text.offsetByCodePoints(0, mid)
            if (fillPaint.measureText(text, 0, endUtf16) <= maxWidth + WIDTH_EPSILON) {
                low = mid
            } else {
                high = mid - 1
            }
        }
        return if (low == 0) 0 else text.offsetByCodePoints(0, low)
    }

    private fun addItem(text: String?, bitmap: Bitmap?, width: Float) {
        setItem(itemCount, text, bitmap, width)
        itemCount++
    }

    private fun setItem(index: Int, text: String?, bitmap: Bitmap?, width: Float) {
        while (items.size <= index) {
            items.add(LayoutItem())
        }
        val item = items[index]
        item.text = text
        item.bitmap = bitmap
        item.width = width
    }

    private fun clearItemCount() {
        itemCount = 0
    }

    private fun resetItems() {
        for (item in items) {
            item.text = null
            item.bitmap = null
            item.width = 0f
        }
        itemCount = 0
    }

    private class LayoutItem {
        var text: String? = null
        var bitmap: Bitmap? = null
        var width: Float = 0f
    }

    companion object {
        /** 返すビットマップの幅の上限 (px)。GPU のテクスチャ上限を超えないため。 */
        const val MAX_BITMAP_WIDTH: Int = 4096

        /** エモート画像の取得を待つ最大時間 (ミリ秒)。 */
        const val EMOTE_FETCH_TIMEOUT_MS: Long = 300L

        private const val EMOTE_CACHE_DIR_NAME = "emotes"
        private const val OUTLINE_WIDTH_RATIO = 1f / 8f
        private const val EMOTE_HEIGHT_RATIO = 1.2f
        private const val ELLIPSIS = "…"
        private const val WIDTH_EPSILON = 0.001f
    }
}
