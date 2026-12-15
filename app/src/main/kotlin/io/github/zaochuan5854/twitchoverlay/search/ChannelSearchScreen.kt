package io.github.zaochuan5854.twitchoverlay.search

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.zaochuan5854.twitchoverlay.onboarding.AccessibilityPromptPolicy
import io.github.zaochuan5854.twitchoverlay.overlay.OverlayAccessibility
import io.github.zaochuan5854.twitchoverlay.overlay.OverlayController
import io.github.zaochuan5854.twitchoverlay.overlay.OverlayPermissions
import io.github.zaochuan5854.twitchoverlay.recent.RecentChannel
import io.github.zaochuan5854.twitchoverlay.twitch.search.ChannelSearchResult
import io.github.zaochuan5854.twitchoverlay.ui.AccessibilityExplanationFlow
import java.text.NumberFormat
import kotlinx.coroutines.launch

@Composable
fun ChannelSearchScreen(
    viewModel: ChannelSearchViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var pendingStart by remember { mutableStateOf<RecentChannel?>(null) }
    var showPermissionDialog by remember { mutableStateOf(false) }
    var awaitingOverlaySettings by remember { mutableStateOf(false) }
    var showAccessibilityPrompt by remember { mutableStateOf(false) }
    var awaitingAccessibilitySettings by remember { mutableStateOf(false) }
    var accessibilityPromptChannel by remember { mutableStateOf<RecentChannel?>(null) }
    var resolvingStart by remember { mutableStateOf(false) }

    fun doStart(channel: RecentChannel) {
        OverlayController.start(context, channel.login)
        viewModel.addRecentChannel(channel)
        pendingStart = null
        showPermissionDialog = false
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // 許可・拒否にかかわらず開始する。
        pendingStart?.let { channel -> doStart(channel) }
    }

    fun launchNotificationOrStart(channel: RecentChannel) {
        pendingStart = channel
        val needsNotificationPermission =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
        if (needsNotificationPermission) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            doStart(channel)
        }
    }

    /**
     * オーバーレイ権限がそろった後、初回だけ互換モードの説明を出す。
     * すでに説明済み (またはユーザーがサービスを有効に済み) ならそのまま開始する。
     */
    fun proceedAfterOverlayPermission(channel: RecentChannel) {
        pendingStart = channel
        if (resolvingStart) return
        resolvingStart = true
        scope.launch {
            try {
                val promptShown = viewModel.isAccessibilityPromptShown()
                val accessibilityEnabled = OverlayAccessibility.isEnabled(context)
                if (AccessibilityPromptPolicy.shouldShowPrompt(promptShown, accessibilityEnabled)) {
                    viewModel.markAccessibilityPromptShown()
                    accessibilityPromptChannel = channel
                    showAccessibilityPrompt = true
                } else {
                    if (!promptShown) viewModel.markAccessibilityPromptShown()
                    launchNotificationOrStart(channel)
                }
            } finally {
                resolvingStart = false
            }
        }
    }

    fun requestStart(channel: RecentChannel) {
        pendingStart = channel
        if (OverlayPermissions.canDrawOverlays(context)) {
            proceedAfterOverlayPermission(channel)
        } else {
            showPermissionDialog = true
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (awaitingOverlaySettings) {
                    awaitingOverlaySettings = false
                    val channel = pendingStart
                    if (channel != null) {
                        if (OverlayPermissions.canDrawOverlays(context)) {
                            showPermissionDialog = false
                            proceedAfterOverlayPermission(channel)
                        } else {
                            showPermissionDialog = true
                        }
                    }
                }
                if (awaitingAccessibilitySettings) {
                    awaitingAccessibilitySettings = false
                    val channel = accessibilityPromptChannel ?: pendingStart
                    accessibilityPromptChannel = null
                    if (channel != null) {
                        launchNotificationOrStart(channel)
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(modifier = modifier.fillMaxSize()) {
        OutlinedTextField(
            value = uiState.query,
            onValueChange = viewModel::onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text("チャンネル名で検索") },
            singleLine = true,
            trailingIcon = if (uiState.query.isNotEmpty()) {
                {
                    TextButton(onClick = { viewModel.onQueryChange("") }) {
                        Text("クリア")
                    }
                }
            } else {
                null
            },
        )

        when {
            uiState.query.isBlank() -> RecentChannelsSection(
                recentChannels = uiState.recentChannels,
                onChannelClick = { channel -> requestStart(channel) },
            )

            uiState.isLoading -> LoadingSection()

            uiState.errorMessage != null -> SearchErrorSection(
                message = uiState.errorMessage.orEmpty(),
                login = uiState.query.trim(),
                onStartDirectly = {
                    val login = uiState.query.trim()
                    requestStart(RecentChannel(login = login, displayName = login))
                },
            )

            uiState.results.isNotEmpty() -> SearchResultsSection(
                results = uiState.results,
                onChannelClick = { result ->
                    requestStart(
                        RecentChannel(
                            login = result.login,
                            displayName = result.displayName,
                            profileImageUrl = result.profileImageUrl,
                        )
                    )
                },
            )

            uiState.hasSearched -> EmptyResultsSection(query = uiState.query.trim())

            else -> Unit
        }
    }

    if (showAccessibilityPrompt) {
        AccessibilityExplanationFlow(
            onDismiss = {
                showAccessibilityPrompt = false
                val channel = accessibilityPromptChannel
                accessibilityPromptChannel = null
                if (channel != null) {
                    launchNotificationOrStart(channel)
                }
            },
            onOpenAccessibilitySettings = {
                showAccessibilityPrompt = false
                awaitingAccessibilitySettings = true
                context.startActivity(OverlayAccessibility.settingsIntent())
            },
        )
    }

    if (showPermissionDialog) {
        AlertDialog(
            onDismissRequest = {
                showPermissionDialog = false
                pendingStart = null
            },
            title = { Text("オーバーレイの権限が必要です") },
            text = {
                Text(
                    "コメントを他のアプリの上に重ねて表示するには、「他のアプリの上に重ねて表示」の権限が必要です。設定画面で許可してください。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPermissionDialog = false
                        awaitingOverlaySettings = true
                        context.startActivity(OverlayPermissions.overlayPermissionIntent(context))
                    }
                ) {
                    Text("設定を開く")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showPermissionDialog = false
                        pendingStart = null
                    }
                ) {
                    Text("キャンセル")
                }
            },
        )
    }
}

@Composable
private fun SearchResultsSection(
    results: List<ChannelSearchResult>,
    onChannelClick: (ChannelSearchResult) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(items = results, key = { it.id.ifBlank { it.login } }) { result ->
            ChannelResultRow(result = result, onClick = { onChannelClick(result) })
        }
    }
}

@Composable
private fun ChannelResultRow(
    result: ChannelSearchResult,
    onClick: () -> Unit,
) {
    val stream = result.stream
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelAvatar(
                profileImageUrl = result.profileImageUrl,
                displayName = result.displayName,
                size = 52.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = result.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (stream != null) {
                        Spacer(Modifier.width(8.dp))
                        LiveBadge()
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = NumberFormat.getIntegerInstance().format(stream.viewersCount),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                if (stream != null) {
                    val title = stream.title
                    if (title != null && title.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val gameName = stream.gameName
                    if (gameName != null && gameName.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = gameName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "オフライン",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentChannelsSection(
    recentChannels: List<RecentChannel>,
    onChannelClick: (RecentChannel) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(
                text = "最近見たチャンネル",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        if (recentChannels.isEmpty()) {
            item {
                Text(
                    text = "検索してチャンネルを選ぶと、ここに履歴が表示されます。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(items = recentChannels, key = { it.login }) { channel ->
                Card(
                    onClick = { onChannelClick(channel) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChannelAvatar(
                            profileImageUrl = channel.profileImageUrl,
                            displayName = channel.displayName,
                            size = 44.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = channel.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (channel.displayName != channel.login) {
                                Text(
                                    text = "@${channel.login}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingSection() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text(
                text = "検索中…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SearchErrorSection(
    message: String,
    login: String,
    onStartDirectly: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "検索に失敗しました",
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onStartDirectly,
            enabled = login.isNotEmpty(),
        ) {
            Text("このチャンネル名で開始")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "「$login」をチャンネル名として開始します",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun EmptyResultsSection(query: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "「$query」に一致するチャンネルが見つかりませんでした。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun LiveBadge() {
    Surface(
        color = Color(0xFFE53935),
        contentColor = Color.White,
        shape = RoundedCornerShape(4.dp),
    ) {
        Text(
            text = "LIVE",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

@Composable
private fun ChannelAvatar(
    profileImageUrl: String?,
    displayName: String,
    size: Dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = displayName.trim().take(1).uppercase().ifEmpty { "?" },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        if (!profileImageUrl.isNullOrBlank()) {
            AsyncImage(
                model = profileImageUrl,
                contentDescription = displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}
