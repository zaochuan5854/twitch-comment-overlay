package io.github.zaochuan5854.twitchoverlay.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.zaochuan5854.twitchoverlay.overlay.CustomPowerSettings
import io.github.zaochuan5854.twitchoverlay.overlay.OverlaySettings
import io.github.zaochuan5854.twitchoverlay.overlay.OverlaySettingsStore
import io.github.zaochuan5854.twitchoverlay.overlay.PowerPreset
import io.github.zaochuan5854.twitchoverlay.overlay.PowerPresetTransitions
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val store: OverlaySettingsStore,
) : ViewModel() {
    val settings: StateFlow<OverlaySettings> = store.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = OverlaySettings(),
    )

    fun update(transform: (OverlaySettings) -> OverlaySettings) {
        viewModelScope.launch {
            store.update(transform)
        }
    }

    fun selectPreset(preset: PowerPreset) {
        update { PowerPresetTransitions.selectPreset(it, preset) }
    }

    fun editPower(
        hardwareHz: Float,
        edit: (CustomPowerSettings) -> CustomPowerSettings,
    ) {
        update { PowerPresetTransitions.editPower(it, hardwareHz, edit) }
    }

    companion object {
        fun factory(store: OverlaySettingsStore): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SettingsViewModel(store)
            }
        }
    }
}
