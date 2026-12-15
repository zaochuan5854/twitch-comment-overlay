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
    /** 文字の色 (0xRRGGBB。アルファは常に不透明として扱う)。 */
    val textColor: Int = 0xFFFFFF,
    /** 縁取りの色 (0xRRGGBB。アルファは常に不透明として扱う)。 */
    val outlineColor: Int = 0x000000,
    /**
     * コメントの不透明度 (%)。10〜100。
     *
     * オーバーレイウィンドウの alpha に掛けて適用する (描画コストなし)。
     * Android 12 以降はタッチを下のアプリに通すためウィンドウの alpha に上限 (通常 0.8) があるので、
     * 実際の不透明度は「上限 × この値」になる。100% でも上限以上にはならない。
     */
    val opacityPercent: Int = 100,
    /**
     * CPU の省電力ヒント (ADPF、`PerformanceHintManager`) を使うか。
     * 描画スレッドが「目標時間に対して実際どれだけかかったか」を OS に伝え、OS が CPU のクロックや
     * コアを低めに選べるようにする。Android 12 (API 31) 未満では何もしない。
     */
    val adpfEnabled: Boolean = true,
    /**
     * 低解像度で描くか (省電力)。描画バッファを [LOW_RESOLUTION_SCALE] 倍の解像度にし、
     * 表示側で拡大する。GPU とメモリ帯域の負荷が減る代わりに文字が少しぼやける。GL 版のみ。
     */
    val lowResolution: Boolean = false,
) {
    companion object {
        val DURATION_RANGE = 2f..10f
        val FPS_CHOICES = listOf(30, 60, 90, 120)
        val TEXT_SIZE_RANGE = 12f..64f
        val DISPLAY_AREA_RANGE = 10..100
        val MAX_COMMENTS_RANGE = 10..300
        val OPACITY_RANGE = 10..100

        /** [lowResolution] のときの描画バッファの縦横の倍率。 */
        const val LOW_RESOLUTION_SCALE = 0.75f

        /** 色の選択肢 (ニコニコ動画の基本色に合わせた並び)。0xRRGGBB。 */
        val COLOR_PRESETS: List<Int> = listOf(
            0xFFFFFF, // white
            0xFF0000, // red
            0xFF8080, // pink
            0xFFC000, // orange
            0xFFFF00, // yellow
            0x00FF00, // green
            0x00FFFF, // cyan
            0x0000FF, // blue
            0xC000FF, // purple
            0x000000, // black
        )
    }

    /** 範囲外の値を範囲内に丸めたコピー。 */
    fun coerced(): OverlaySettings = copy(
        durationSec = durationSec.coerceIn(DURATION_RANGE),
        fps = FPS_CHOICES.minBy { kotlin.math.abs(it - fps) },
        textSizeSp = textSizeSp.coerceIn(TEXT_SIZE_RANGE),
        displayAreaPercent = displayAreaPercent.coerceIn(DISPLAY_AREA_RANGE),
        maxComments = maxComments.coerceIn(MAX_COMMENTS_RANGE),
        textColor = textColor and 0xFFFFFF,
        outlineColor = outlineColor and 0xFFFFFF,
        opacityPercent = opacityPercent.coerceIn(OPACITY_RANGE),
    )

    /** 描画用の ARGB (アルファ 0xFF) の文字色。 */
    val textColorArgb: Int get() = textColor or OPAQUE

    /** 描画用の ARGB (アルファ 0xFF) の縁取り色。 */
    val outlineColorArgb: Int get() = outlineColor or OPAQUE
}

private const val OPAQUE: Int = -0x1000000 // 0xFF000000
