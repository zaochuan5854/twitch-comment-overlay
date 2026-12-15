package io.github.zaochuan5854.twitchoverlay.overlay

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.overlaySettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "overlay_settings")

/**
 * [OverlaySettings] の保存先 (DataStore Preferences)。設定画面 (:app) が書き、オーバーレイ (:overlay) が読む。
 */
class OverlaySettingsStore(context: Context) {
    private val dataStore = context.applicationContext.overlaySettingsDataStore

    val settings: Flow<OverlaySettings> = dataStore.data
        .map { p -> read(p).coerced() }
        .distinctUntilChanged()

    suspend fun update(transform: (OverlaySettings) -> OverlaySettings) {
        dataStore.edit { p ->
            val next = transform(read(p)).coerced()
            p[DURATION] = next.durationSec
            p[FPS] = next.fps
            p[TEXT_SIZE] = next.textSizeSp
            p[DISPLAY_AREA] = next.displayAreaPercent
            p[MAX_COMMENTS] = next.maxComments
            p[SHOW_EMOTES] = next.showEmotes
            p[TEXT_COLOR] = next.textColor
            p[OUTLINE_COLOR] = next.outlineColor
            p[OPACITY] = next.opacityPercent
            p[ADPF] = next.adpfEnabled
            p[LOW_RESOLUTION] = next.lowResolution
        }
    }

    private fun read(p: Preferences): OverlaySettings {
        val d = OverlaySettings()
        return OverlaySettings(
            durationSec = p[DURATION] ?: d.durationSec,
            fps = p[FPS] ?: d.fps,
            textSizeSp = p[TEXT_SIZE] ?: d.textSizeSp,
            displayAreaPercent = p[DISPLAY_AREA] ?: d.displayAreaPercent,
            maxComments = p[MAX_COMMENTS] ?: d.maxComments,
            showEmotes = p[SHOW_EMOTES] ?: d.showEmotes,
            textColor = p[TEXT_COLOR] ?: d.textColor,
            outlineColor = p[OUTLINE_COLOR] ?: d.outlineColor,
            opacityPercent = p[OPACITY] ?: d.opacityPercent,
            adpfEnabled = p[ADPF] ?: d.adpfEnabled,
            lowResolution = p[LOW_RESOLUTION] ?: d.lowResolution,
        )
    }

    private companion object {
        val DURATION = floatPreferencesKey("duration_sec")
        val FPS = intPreferencesKey("fps")
        val TEXT_SIZE = floatPreferencesKey("text_size_sp")
        val DISPLAY_AREA = intPreferencesKey("display_area_percent")
        val MAX_COMMENTS = intPreferencesKey("max_comments")
        val SHOW_EMOTES = booleanPreferencesKey("show_emotes")
        val TEXT_COLOR = intPreferencesKey("text_color")
        val OUTLINE_COLOR = intPreferencesKey("outline_color")
        val OPACITY = intPreferencesKey("opacity_percent")
        val ADPF = booleanPreferencesKey("adpf_enabled")
        val LOW_RESOLUTION = booleanPreferencesKey("low_resolution")
    }
}
