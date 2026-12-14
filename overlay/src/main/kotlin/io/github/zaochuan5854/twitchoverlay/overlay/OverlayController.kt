package io.github.zaochuan5854.twitchoverlay.overlay

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * アプリ (:app) からオーバーレイを操作する入口。
 *
 * 呼び出し側の前提: [OverlayPermissions.canDrawOverlays] が true であること。
 * POST_NOTIFICATIONS の実行時権限は呼び出し側 (:app) が事前に要求する (拒否されていても start は動く)。
 */
object OverlayController {
    /** オーバーレイ (前面サービス) を起動し、[channelLogin] のコメントを流し始める。動作中なら接続先を切り替える。 */
    fun start(context: Context, channelLogin: String) {
        // 空のまま前面サービスを起動すると、サービスが startForeground せずに終了してクラッシュするため弾く。
        val login = channelLogin.trim().removePrefix("#").lowercase()
        if (login.isEmpty()) return
        val intent = Intent(context, OverlayService::class.java).apply {
            action = OverlayService.ACTION_START
            putExtra(OverlayService.EXTRA_CHANNEL, login)
        }
        context.startForegroundService(intent)
    }

    /** オーバーレイを停止する。動作していなければ何もしない。 */
    fun stop(context: Context) {
        context.stopService(Intent(context, OverlayService::class.java))
    }

    internal val mutableState = MutableStateFlow<OverlayState>(OverlayState.Stopped)

    /** 現在の状態。UI の表示に使う。サービスが更新する。 */
    val state: StateFlow<OverlayState> = mutableState.asStateFlow()
}

sealed interface OverlayState {
    data object Stopped : OverlayState
    data class Running(val channelLogin: String, val paused: Boolean) : OverlayState
}

object OverlayPermissions {
    fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

    /** 「他のアプリの上に重ねて表示」の設定画面を開く Intent。 */
    fun overlayPermissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
}
