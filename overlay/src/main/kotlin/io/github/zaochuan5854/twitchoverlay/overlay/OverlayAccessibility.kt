package io.github.zaochuan5854.twitchoverlay.overlay

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityManager

/**
 * オーバーレイの互換モード (アクセシビリティサービス) に関する補助関数。
 *
 * サービスはユーザーがシステム設定で有効にしたときだけ接続される。
 * アプリから直接 ON / OFF を切り替えることはできない。
 */
object OverlayAccessibility {
    /**
     * このアプリの [OverlayAccessibilityService] がシステム設定で有効になっているか。
     *
     * `AccessibilityManager.getEnabledAccessibilityServiceList` から判定する。
     * 設定画面の表示状態は画面の再開時 (ON_RESUME) に呼び出して更新する。
     */
    fun isEnabled(context: Context): Boolean {
        val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
        val enabledServices = try {
            manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        } catch (e: RuntimeException) {
            return false
        } ?: return false
        val expected = ComponentName(
            context.packageName,
            OverlayAccessibilityService::class.java.name,
        )
        return enabledServices.any { info ->
            val serviceInfo = info.resolveInfo?.serviceInfo ?: return@any false
            serviceInfo.packageName == expected.packageName &&
                serviceInfo.name == expected.className
        }
    }

    /** システムの「アクセシビリティ」設定画面を開く Intent。 */
    fun settingsIntent(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
}
