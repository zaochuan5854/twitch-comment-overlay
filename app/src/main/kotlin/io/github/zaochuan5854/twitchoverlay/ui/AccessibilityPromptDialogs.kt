package io.github.zaochuan5854.twitchoverlay.ui

import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import io.github.zaochuan5854.twitchoverlay.onboarding.AccessibilityPromptPolicy
import io.github.zaochuan5854.twitchoverlay.onboarding.installSourcePackageName

/**
 * 互換モード (アクセシビリティ) の説明ダイアログ。
 *
 * 「有効にする」で、必要なら Android 13 以降の制限付き設定の手順を挟んでから
 * [onOpenAccessibilitySettings] を呼ぶ。「今はしない」や画面外・戻る操作では [onDismiss]。
 * 初回オンボーディングと設定画面の両方から使う。
 */
@Composable
fun AccessibilityExplanationFlow(
    onDismiss: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val needsRestrictedGuide = remember(context) {
        AccessibilityPromptPolicy.needsRestrictedSettingsGuide(
            sdkInt = Build.VERSION.SDK_INT,
            installerPackageName = installSourcePackageName(context),
        )
    }
    var showRestrictedGuide by rememberSaveable { mutableStateOf(false) }

    if (showRestrictedGuide) {
        AlertDialog(
            onDismissRequest = { showRestrictedGuide = false },
            title = { Text("制限付き設定の許可が必要です") },
            text = {
                Column {
                    Text(
                        "ストア以外からインストールしたアプリは、Android 13 以降、" +
                            "アクセシビリティを ON にする前に「制限付き設定」の許可が必要です。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { uriHandler.openUri(RESTRICTED_SETTINGS_HELP_URL) }) {
                        Text("許可の方法を見る (Google のヘルプ)")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onOpenAccessibilitySettings) {
                    Text("設定を開く")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestrictedGuide = false }) {
                    Text("戻る")
                }
            },
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("一部のアプリでタップが効かないときは") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        "GitHub や銀行アプリなど一部のアプリは、安全のため、コメント表示中のタップを受け付けません。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "「アクセシビリティ」を ON にすると、これらのアプリでもタップできます。" +
                            "画面の内容を読んだり操作したりはしません。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "ON にするときに Android が出す強い警告は、この設定を使うアプリ共通のものです。" +
                            "銀行アプリによっては警告が出ることがあります。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "OFF のままでも使えます。あとから設定で変更できます。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (needsRestrictedGuide) {
                            showRestrictedGuide = true
                        } else {
                            onOpenAccessibilitySettings()
                        }
                    },
                ) {
                    Text("有効にする")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text("今はしない")
                }
            },
        )
    }
}

/** 制限付き設定の説明と許可の方法 (Google 公式ヘルプ)。 */
private const val RESTRICTED_SETTINGS_HELP_URL = "https://support.google.com/android/answer/12623953?hl=ja"
