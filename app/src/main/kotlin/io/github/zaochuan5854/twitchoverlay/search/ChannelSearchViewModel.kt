package io.github.zaochuan5854.twitchoverlay.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.zaochuan5854.twitchoverlay.overlay.OverlaySettingsStore
import io.github.zaochuan5854.twitchoverlay.recent.RecentChannel
import io.github.zaochuan5854.twitchoverlay.recent.RecentChannelsRepository
import io.github.zaochuan5854.twitchoverlay.twitch.search.ChannelSearch
import io.github.zaochuan5854.twitchoverlay.twitch.search.ChannelSearchException
import io.github.zaochuan5854.twitchoverlay.twitch.search.ChannelSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChannelSearchUiState(
    val query: String = "",
    val results: List<ChannelSearchResult> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    /** 現在の入力に対して検索が完了したか (0 件表示の判定に使う)。 */
    val hasSearched: Boolean = false,
    val recentChannels: List<RecentChannel> = emptyList(),
)

class ChannelSearchViewModel(
    private val channelSearch: ChannelSearch,
    private val recentChannelsRepository: RecentChannelsRepository,
    private val accessibilityPromptStore: OverlaySettingsStore? = null,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val _uiState = MutableStateFlow(ChannelSearchUiState())
    val uiState: StateFlow<ChannelSearchUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            recentChannelsRepository.recentChannels.collect { channels ->
                _uiState.update { it.copy(recentChannels = channels) }
            }
        }
        viewModelScope.launch {
            // collectLatest で入力が変わるたびに前のデバウンス待ち・検索を即座に取り消す。
            query.collectLatest { rawQuery ->
                val trimmed = rawQuery.trim()
                if (trimmed.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            results = emptyList(),
                            isLoading = false,
                            errorMessage = null,
                            hasSearched = false,
                        )
                    }
                    return@collectLatest
                }
                delay(SEARCH_DEBOUNCE_MS)
                _uiState.update {
                    it.copy(
                        results = emptyList(),
                        isLoading = true,
                        errorMessage = null,
                        hasSearched = false,
                    )
                }
                try {
                    val results = channelSearch.search(trimmed)
                    _uiState.update {
                        it.copy(
                            results = results,
                            isLoading = false,
                            errorMessage = null,
                            hasSearched = true,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ChannelSearchException) {
                    showSearchError(e)
                } catch (e: Exception) {
                    showSearchError(e)
                }
            }
        }
    }

    private fun showSearchError(error: Exception) {
        val message = error.message?.takeIf { it.isNotBlank() } ?: "検索に失敗しました"
        _uiState.update {
            it.copy(
                results = emptyList(),
                isLoading = false,
                errorMessage = message,
                hasSearched = true,
            )
        }
    }

    fun onQueryChange(newQuery: String) {
        if (newQuery == query.value) return
        query.value = newQuery
        _uiState.update { state ->
            if (newQuery.isBlank()) {
                state.copy(
                    query = newQuery,
                    results = emptyList(),
                    isLoading = false,
                    errorMessage = null,
                    hasSearched = false,
                )
            } else {
                state.copy(
                    query = newQuery,
                    results = emptyList(),
                    isLoading = true,
                    errorMessage = null,
                    hasSearched = false,
                )
            }
        }
    }

    fun addRecentChannel(channel: RecentChannel) {
        if (channel.login.isBlank()) return
        viewModelScope.launch {
            recentChannelsRepository.update { current ->
                val withoutDuplicate = current.filterNot {
                    it.login.equals(channel.login, ignoreCase = true)
                }
                (listOf(channel) + withoutDuplicate).take(MAX_RECENT_CHANNELS)
            }
        }
    }

    /** 互換モードの初回説明を表示済みか。保存先が無い (テストなど) 場合は true。 */
    suspend fun isAccessibilityPromptShown(): Boolean {
        val store = accessibilityPromptStore ?: return true
        return runCatching { store.accessibilityPromptShown.first() }.getOrDefault(true)
    }

    /** 互換モードの初回説明を表示済みとして保存する。 */
    suspend fun markAccessibilityPromptShown() {
        val store = accessibilityPromptStore ?: return
        try {
            store.markAccessibilityPromptShown()
        } catch (e: Exception) {
            // 保存に失敗しても開始は続ける。
        }
    }

    companion object {
        const val SEARCH_DEBOUNCE_MS = 300L
        const val MAX_RECENT_CHANNELS = 10

        fun factory(
            channelSearch: ChannelSearch,
            recentChannelsRepository: RecentChannelsRepository,
            accessibilityPromptStore: OverlaySettingsStore? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ChannelSearchViewModel(
                    channelSearch,
                    recentChannelsRepository,
                    accessibilityPromptStore,
                )
            }
        }
    }
}
