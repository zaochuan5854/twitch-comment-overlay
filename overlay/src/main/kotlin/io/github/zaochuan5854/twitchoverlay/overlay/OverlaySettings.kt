package io.github.zaochuan5854.twitchoverlay.overlay

/**
 * オーバーレイの設定。範囲と初期値は docs/DESIGN.md「設定項目」。
 */
data class OverlaySettings(
    /** 流れる時間 (画面を横切る秒数)。2〜10。 */
    val durationSec: Float = 4f,
    /** 描画の上限 fps。30 / 60 / 90 / 120。 */
    val fps: Int = 60,
    /** 文字サイズ (sp)。 */
    val textSizeSp: Float = 28f,
    /** 表示範囲。画面上端から何 % まで。10〜100。 */
    val displayAreaPercent: Int = 100,
    /** 最大同時表示数。10〜300。超えたら到着したコメントを捨てる。 */
    val maxComments: Int = 50,
    /** エモート画像を表示するか。 */
    val showEmotes: Boolean = true,
) {
    companion object {
        val DURATION_RANGE = 2f..10f
        val FPS_CHOICES = listOf(30, 60, 90, 120)
        val TEXT_SIZE_RANGE = 12f..64f
        val DISPLAY_AREA_RANGE = 10..100
        val MAX_COMMENTS_RANGE = 10..300
    }

    /** 範囲外の値を範囲内に丸めたコピー。 */
    fun coerced(): OverlaySettings = copy(
        durationSec = durationSec.coerceIn(DURATION_RANGE),
        fps = FPS_CHOICES.minBy { kotlin.math.abs(it - fps) },
        textSizeSp = textSizeSp.coerceIn(TEXT_SIZE_RANGE),
        displayAreaPercent = displayAreaPercent.coerceIn(DISPLAY_AREA_RANGE),
        maxComments = maxComments.coerceIn(MAX_COMMENTS_RANGE),
    )
}
