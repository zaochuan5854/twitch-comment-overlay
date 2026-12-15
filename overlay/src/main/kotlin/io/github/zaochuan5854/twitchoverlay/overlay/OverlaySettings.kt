package io.github.zaochuan5854.twitchoverlay.overlay

/**
 * オーバーレイの設定。範囲と初期値は docs/DESIGN.md「設定項目」。
 *
 * フレームレート・最大同時表示数・エモート表示・ADPF・低解像度描画は電力プリセット
 * ([preset]) で決まる。カスタムプリセットの値は [custom] に保存しておき、カスタムを
 * 選び直したときに復元する。見た目の設定 (流れる時間・文字サイズ・色・不透明度・表示範囲)
 * はどのプリセットでも変わらない。
 */
data class OverlaySettings(
    /** 流れる時間 (画面を横切る秒数)。2〜10。 */
    val durationSec: Float = 4f,
    /** 文字サイズ (sp)。 */
    val textSizeSp: Float = 28f,
    /** 表示範囲。画面上端から何 % まで。10〜100。 */
    val displayAreaPercent: Int = 100,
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
    /** 電力プリセット。初期値はバランス。 */
    val preset: PowerPreset = PowerPreset.BALANCE,
    /** カスタムプリセットで保持している値。 */
    val custom: CustomPowerSettings = CustomPowerSettings(),
) {
    companion object {
        val DURATION_RANGE = 2f..10f
        val TEXT_SIZE_RANGE = 12f..64f
        val DISPLAY_AREA_RANGE = 10..100
        val MAX_COMMENTS_RANGE = 10..300
        val OPACITY_RANGE = 10..100

        /** 低解像度描画のときの描画バッファの縦横の倍率。 */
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
        textSizeSp = textSizeSp.coerceIn(TEXT_SIZE_RANGE),
        displayAreaPercent = displayAreaPercent.coerceIn(DISPLAY_AREA_RANGE),
        textColor = textColor and 0xFFFFFF,
        outlineColor = outlineColor and 0xFFFFFF,
        opacityPercent = opacityPercent.coerceIn(OPACITY_RANGE),
        custom = custom.copy(
            frameRateDivisor = custom.frameRateDivisor.coerceAtLeast(1),
            maxComments = custom.maxComments.coerceIn(MAX_COMMENTS_RANGE),
        ),
    )

    /** 描画用の ARGB (アルファ 0xFF) の文字色。 */
    val textColorArgb: Int get() = textColor or OPAQUE

    /** 描画用の ARGB (アルファ 0xFF) の縁取り色。 */
    val outlineColorArgb: Int get() = outlineColor or OPAQUE
}

private const val OPAQUE: Int = -0x1000000 // 0xFF000000
