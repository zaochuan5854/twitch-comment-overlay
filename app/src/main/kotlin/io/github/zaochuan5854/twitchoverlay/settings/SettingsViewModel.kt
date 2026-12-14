package io.github.zaochuan5854.twitchoverlay.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.zaochuan5854.twitchoverlay.overlay.OverlaySettings
import io.github.zaochuan5854.twitchoverlay.overlay.OverlaySettingsStore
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

    companion object {
        fun factory(store: OverlaySettingsStore): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SettingsViewModel(store)
            }
        }
    }
}
