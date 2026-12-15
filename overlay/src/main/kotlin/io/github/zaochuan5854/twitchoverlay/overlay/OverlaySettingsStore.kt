package io.github.zaochuan5854.twitchoverlay.overlay

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.overlaySettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "overlay_settings")

/**
 * [OverlaySettings] の保存先 (DataStore Preferences)。設定画面 (:app) が書き、オーバーレイ (:overlay) が読む。
 *
 * 旧バージョンの `fps` などのキーは読まない (アプリは未リリースなので移行しない)。
 */
class OverlaySettingsStore(context: Context) {
    private val dataStore = context.applicationContext.overlaySettingsDataStore

    val settings: Flow<OverlaySettings> = dataStore.data
        .map { p -> read(p).coerced() }
        .distinctUntilChanged()

    /** 互換モードの初回説明を表示したか (`accessibility_prompt_shown`)。 */
    val accessibilityPromptShown: Flow<Boolean> = dataStore.data
        .map { p -> p[ACCESSIBILITY_PROMPT_SHOWN] ?: false }
        .distinctUntilChanged()

    /** 互換モードの初回説明を表示済みとして記録する。 */
    suspend fun markAccessibilityPromptShown() {
        dataStore.edit { p -> p[ACCESSIBILITY_PROMPT_SHOWN] = true }
    }

    suspend fun update(transform: (OverlaySettings) -> OverlaySettings) {
        dataStore.edit { p ->
            val next = transform(read(p)).coerced()
            p[DURATION] = next.durationSec
            p[TEXT_SIZE] = next.textSizeSp
            p[DISPLAY_AREA] = next.displayAreaPercent
            p[TEXT_COLOR] = next.textColor
            p[OUTLINE_COLOR] = next.outlineColor
            p[OPACITY] = next.opacityPercent
            p[PRESET] = next.preset.name
            p[CUSTOM_DIVISOR] = next.custom.frameRateDivisor
            p[CUSTOM_MAX_COMMENTS] = next.custom.maxComments
            p[CUSTOM_SHOW_EMOTES] = next.custom.showEmotes
            p[CUSTOM_ADPF] = next.custom.adpfEnabled
            p[CUSTOM_LOW_RESOLUTION] = next.custom.lowResolution
        }
    }

    private fun read(p: Preferences): OverlaySettings {
        val d = OverlaySettings()
        val presetName = p[PRESET]
        val preset = PowerPreset.entries.firstOrNull { it.name == presetName } ?: d.preset
        val defaultCustom = d.custom
        return OverlaySettings(
            durationSec = p[DURATION] ?: d.durationSec,
            textSizeSp = p[TEXT_SIZE] ?: d.textSizeSp,
            displayAreaPercent = p[DISPLAY_AREA] ?: d.displayAreaPercent,
            textColor = p[TEXT_COLOR] ?: d.textColor,
            outlineColor = p[OUTLINE_COLOR] ?: d.outlineColor,
            opacityPercent = p[OPACITY] ?: d.opacityPercent,
            preset = preset,
            custom = CustomPowerSettings(
                frameRateDivisor = p[CUSTOM_DIVISOR] ?: defaultCustom.frameRateDivisor,
                maxComments = p[CUSTOM_MAX_COMMENTS] ?: defaultCustom.maxComments,
                showEmotes = p[CUSTOM_SHOW_EMOTES] ?: defaultCustom.showEmotes,
                adpfEnabled = p[CUSTOM_ADPF] ?: defaultCustom.adpfEnabled,
                lowResolution = p[CUSTOM_LOW_RESOLUTION] ?: defaultCustom.lowResolution,
            ),
        )
    }

    private companion object {
        val DURATION = floatPreferencesKey("duration_sec")
        val TEXT_SIZE = floatPreferencesKey("text_size_sp")
        val DISPLAY_AREA = intPreferencesKey("display_area_percent")
        val TEXT_COLOR = intPreferencesKey("text_color")
        val OUTLINE_COLOR = intPreferencesKey("outline_color")
        val OPACITY = intPreferencesKey("opacity_percent")
        val PRESET = stringPreferencesKey("power_preset")
        val CUSTOM_DIVISOR = intPreferencesKey("custom_frame_rate_divisor")
        val CUSTOM_MAX_COMMENTS = intPreferencesKey("custom_max_comments")
        val CUSTOM_SHOW_EMOTES = booleanPreferencesKey("custom_show_emotes")
        val CUSTOM_ADPF = booleanPreferencesKey("custom_adpf_enabled")
        val CUSTOM_LOW_RESOLUTION = booleanPreferencesKey("custom_low_resolution")
        val ACCESSIBILITY_PROMPT_SHOWN = booleanPreferencesKey("accessibility_prompt_shown")
    }
}
