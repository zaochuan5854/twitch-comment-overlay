package io.github.zaochuan5854.twitchoverlay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.zaochuan5854.twitchoverlay.AppContainer
import io.github.zaochuan5854.twitchoverlay.overlay.OverlayController
import io.github.zaochuan5854.twitchoverlay.overlay.OverlayState
import io.github.zaochuan5854.twitchoverlay.search.ChannelSearchScreen
import io.github.zaochuan5854.twitchoverlay.search.ChannelSearchViewModel
import io.github.zaochuan5854.twitchoverlay.settings.SettingsScreen
import io.github.zaochuan5854.twitchoverlay.settings.SettingsViewModel

private const val TAB_CHANNEL_SEARCH = 0
private const val TAB_SETTINGS = 1

@Composable
fun AppRoot(container: AppContainer) {
    val channelViewModel: ChannelSearchViewModel = viewModel(
        factory = ChannelSearchViewModel.factory(
            channelSearch = container.channelSearch,
            recentChannelsRepository = container.recentChannelsRepository,
            accessibilityPromptStore = container.overlaySettingsStore,
        )
    )
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(container.overlaySettingsStore)
    )

    var selectedTab by rememberSaveable { mutableIntStateOf(TAB_CHANNEL_SEARCH) }
    val context = LocalContext.current
    val overlayState by OverlayController.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .statusBarsPadding()
            ) {
                val running = overlayState
                if (running is OverlayState.Running) {
                    OverlayRunningBanner(
                        state = running,
                        onStop = { OverlayController.stop(context) },
                    )
                }
                AppTopBar(
                    title = if (selectedTab == TAB_CHANNEL_SEARCH) "チャンネル" else "設定"
                )
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == TAB_CHANNEL_SEARCH,
                    onClick = { selectedTab = TAB_CHANNEL_SEARCH },
                    icon = {
                        Text(if (selectedTab == TAB_CHANNEL_SEARCH) "●" else "○")
                    },
                    label = { Text("チャンネル") },
                )
                NavigationBarItem(
                    selected = selectedTab == TAB_SETTINGS,
                    onClick = { selectedTab = TAB_SETTINGS },
                    icon = {
                        Text(if (selectedTab == TAB_SETTINGS) "●" else "○")
                    },
                    label = { Text("設定") },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                TAB_CHANNEL_SEARCH -> ChannelSearchScreen(
                    viewModel = channelViewModel,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> SettingsScreen(
                    viewModel = settingsViewModel,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun AppTopBar(title: String) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
            )
        }
    }
}

@Composable
private fun OverlayRunningBanner(
    state: OverlayState.Running,
    onStop: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (state.paused) "一時停止中" else "オーバーレイ動作中",
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    text = state.channelLogin,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(onClick = onStop) {
                Text("停止")
            }
        }
    }
}
