package io.github.zaochuan5854.twitchoverlay.overlay.render

import android.graphics.Bitmap
import io.github.zaochuan5854.twitchoverlay.twitch.chat.ChatMessage

/**
 * コメントの見た目。
 *
 * @property textSizePx 文字サイズ (px)。
 * @property textColorArgb 文字の色 (ARGB、アルファ 0xFF)。
 * @property outlineColorArgb 縁取りの色 (ARGB、アルファ 0xFF)。
 * @property showEmotes false ならエモートを画像にせず、エモート名の文字として描く。
 */
data class CommentStyle(
    val textSizePx: Float,
    val textColorArgb: Int,
    val outlineColorArgb: Int,
    val showEmotes: Boolean,
)

/**
 * コメント 1 件を 1 枚のビットマップにする。docs/DESIGN.md 7 章「コメントのビットマップ化」。
 *
 * - 1 行。縁取りを描いてから塗りを描く。エモートは文字の高さに合わせてインラインで描く。
 * - 返すビットマップの幅と高さが、配置計算の w と h になる (余白を含めてよい)。
 * - ワーカースレッドから呼ぶ。エモート画像の取得を待つことがあるため suspend。
 */
interface CommentRasterizer {
    /** 本文が空白だけなどで描くものがなければ null。 */
    suspend fun rasterize(message: ChatMessage, style: CommentStyle): Bitmap?
}
