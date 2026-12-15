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
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        "このアプリはストア以外からインストールされています。Android 13 以降では、" +
                            "このアプリのアクセシビリティを ON にする前に、次の手順で許可が必要です。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "1. 設定 → アプリ → このアプリ",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "2. 右上のメニュー（⋮）→「制限付き設定を許可」",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "そのあと、設定 → アクセシビリティ → このアプリ → ON にしてください。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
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
                        "GitHub や銀行のアプリなど、安全のため「上に何か表示されているとタップを受け付けない」" +
                            "アプリがあります。コメントが流れている間、そうしたアプリではタップが効かないことがあります。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "このアプリの「アクセシビリティ」を ON にすると、コメントの表示方法が切り替わり、" +
                            "そうしたアプリでも普通にタップできるようになります。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "ON にしても、このアプリが画面の内容を読んだり、画面を操作したりすることはありません。" +
                            "コメントを表示するだけです。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "ON にするとき、Android は「端末のすべての操作を監視・制御できる」といった強い警告を表示します。" +
                            "これはこの設定を使うすべてのアプリに共通する標準の文言です。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "銀行や決済のアプリによっては、アクセシビリティを使うアプリが入っていると警告を表示することがあります。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "ON にしなくてもアプリは使えます。ほとんどのアプリはそのまま普通にタップできます。" +
                            "あとから設定画面で変更できます。",
                        style = MaterialTheme.typography.bodyMedium,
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
