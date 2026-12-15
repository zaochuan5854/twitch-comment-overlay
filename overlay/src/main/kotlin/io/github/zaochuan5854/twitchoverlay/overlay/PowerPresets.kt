package io.github.zaochuan5854.twitchoverlay.overlay

/** 電力プリセット。初期値は [BALANCE]。 */
enum class PowerPreset {
    PERFORMANCE,
    BALANCE,
    BATTERY,
    CUSTOM,
}

/**
 * カスタムプリセットの設定。フレームレートは fps ではなく画面のリフレッシュレートを割る
 * 整数 [frameRateDivisor] で保存する (画面のリフレッシュレートが変わっても整数の約数を保つため)。
 */
data class CustomPowerSettings(
    /** 画面のリフレッシュレートを割る整数 d。fps = hz / d。 */
    val frameRateDivisor: Int = 2,
    val maxComments: Int = 50,
    val showEmotes: Boolean = true,
    val adpfEnabled: Boolean = true,
    val lowResolution: Boolean = false,
)

/** [OverlaySettings] と画面のハードウェアリフレッシュレートから解決した、実際に使う値。 */
data class EffectiveOverlaySettings(
    val frameRateDivisor: Int,
    val fps: Float,
    val maxComments: Int,
    val showEmotes: Boolean,
    val adpfEnabled: Boolean,
    val preferPowerEfficiency: Boolean,
    val lowResolution: Boolean,
)

/**
 * 設定と画面のハードウェアリフレッシュレートから、エンジンとレンダラが使う値を求める純粋な計算。
 * 見た目の設定 (文字サイズ・色・不透明度・表示範囲・流れる時間) はプリセットの対象外。
 */
object OverlaySettingsResolver {
    /** 画面情報が取れないときの仮のリフレッシュレート。表示情報が届いたら再解決する。 */
    private const val FALLBACK_HARDWARE_HZ = 60f

    /** バランスが選ぶ fps の上限。 */
    const val BALANCE_MAX_FPS: Float = 72f

    /** バッテリーが選ぶ fps の上限。 */
    const val BATTERY_MAX_FPS: Float = 36f

    fun resolve(settings: OverlaySettings, hardwareHz: Float): EffectiveOverlaySettings {
        val hz = FrameRateOptions.normalizeHardwareHz(hardwareHz).let { hz ->
            if (hz > 0f) hz else FALLBACK_HARDWARE_HZ
        }
        return when (settings.preset) {
            PowerPreset.PERFORMANCE -> EffectiveOverlaySettings(
                frameRateDivisor = 1,
                fps = hz,
                maxComments = 100,
                showEmotes = true,
                adpfEnabled = true,
                preferPowerEfficiency = false,
                lowResolution = false,
            )

            PowerPreset.BALANCE -> {
                val option = FrameRateOptions.optionsFor(hz)
                    .firstOrNull { it.fps <= BALANCE_MAX_FPS }
                    ?: FrameRateOptions.optionsFor(hz).lastOrNull()
                    ?: FrameRateOption(1, hz)
                EffectiveOverlaySettings(
                    frameRateDivisor = option.divisor,
                    fps = option.fps,
                    maxComments = 50,
                    showEmotes = true,
                    adpfEnabled = true,
                    preferPowerEfficiency = true,
                    lowResolution = false,
                )
            }

            PowerPreset.BATTERY -> {
                val option = FrameRateOptions.optionsFor(hz)
                    .firstOrNull { it.fps <= BATTERY_MAX_FPS }
                    ?: FrameRateOptions.optionsFor(hz).lastOrNull()
                    ?: FrameRateOption(2, hz / 2f)
                EffectiveOverlaySettings(
                    frameRateDivisor = option.divisor,
                    fps = option.fps,
                    maxComments = 30,
                    showEmotes = true,
                    adpfEnabled = true,
                    preferPowerEfficiency = true,
                    lowResolution = false,
                )
            }

            PowerPreset.CUSTOM -> {
                val custom = settings.custom
                val option = FrameRateOptions.optionForStoredDivisor(hz, custom.frameRateDivisor)
                    ?: FrameRateOption(1, hz)
                EffectiveOverlaySettings(
                    frameRateDivisor = option.divisor,
                    fps = option.fps,
                    maxComments = custom.maxComments.coerceIn(OverlaySettings.MAX_COMMENTS_RANGE),
                    showEmotes = custom.showEmotes,
                    adpfEnabled = custom.adpfEnabled,
                    preferPowerEfficiency = true,
                    lowResolution = custom.lowResolution,
                )
            }
        }
    }
}

/**
 * プリセットの選択と、非カスタムプリセットからの編集 (カスタムへの自動切り替え) の純粋な処理。
 */
object PowerPresetTransitions {
    fun selectPreset(settings: OverlaySettings, preset: PowerPreset): OverlaySettings =
        settings.copy(preset = preset)

    /** [settings] のプリセットを解決した値を、カスタムの初期値として取り出す。 */
    fun customValuesFromResolved(
        settings: OverlaySettings,
        hardwareHz: Float,
    ): CustomPowerSettings {
        val effective = OverlaySettingsResolver.resolve(settings, hardwareHz)
        return CustomPowerSettings(
            frameRateDivisor = effective.frameRateDivisor,
            maxComments = effective.maxComments,
            showEmotes = effective.showEmotes,
            adpfEnabled = effective.adpfEnabled,
            lowResolution = effective.lowResolution,
        )
    }

    /**
     * プリセットで決まる項目を編集する。
     * - 既にカスタムなら、保存済みのカスタム値を編集する。
     * - 非カスタムなら、そのプリセットの解決値を起点に編集を適用し、カスタムに切り替える。
     */
    fun editPower(
        settings: OverlaySettings,
        hardwareHz: Float,
        edit: (CustomPowerSettings) -> CustomPowerSettings,
    ): OverlaySettings {
        if (settings.preset == PowerPreset.CUSTOM) {
            return settings.copy(custom = edit(settings.custom).coerced())
        }
        val base = customValuesFromResolved(settings, hardwareHz)
        return settings.copy(
            preset = PowerPreset.CUSTOM,
            custom = edit(base).coerced(),
        )
    }

    private fun CustomPowerSettings.coerced(): CustomPowerSettings = copy(
        frameRateDivisor = frameRateDivisor.coerceAtLeast(1),
        maxComments = maxComments.coerceIn(OverlaySettings.MAX_COMMENTS_RANGE),
    )
}
