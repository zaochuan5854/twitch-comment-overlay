package io.github.zaochuan5854.twitchoverlay.onboarding

import android.content.Context
import android.content.pm.PackageManager

/**
 * このアプリをインストールしたパッケージ名を返す。
 * 取得できない場合 (ADB インストールなど) や失敗時は null。
 */
internal fun installSourcePackageName(context: Context): String? {
    val packageManager = context.packageManager
    return try {
        packageManager.getInstallSourceInfo(context.packageName).installingPackageName
    } catch (e: PackageManager.NameNotFoundException) {
        null
    } catch (e: RuntimeException) {
        null
    }
}
