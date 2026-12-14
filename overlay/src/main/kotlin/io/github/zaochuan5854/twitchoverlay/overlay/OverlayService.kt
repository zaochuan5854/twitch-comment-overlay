package io.github.zaochuan5854.twitchoverlay.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Display
import androidx.lifecycle.LifecycleService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * オーバーレイの前面サービス。
 *
 * オーバーレイウィンドウの表示と、通知からの一時停止・停止を担当する。
 * コメントの受信・描画はまだつないでいない (TODO(P4))。
 */
class OverlayService : LifecycleService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var overlayWindow: OverlayWindow
    private lateinit var notificationManager: NotificationManager
    private lateinit var displayManager: DisplayManager

    private var channelLogin: String? = null
    private var paused: Boolean = false
    private var screenInteractive: Boolean = true
    private var foregroundStarted: Boolean = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> setScreenInteractive(false)
                Intent.ACTION_SCREEN_ON -> setScreenInteractive(true)
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) {
                overlayWindow.onDisplayChanged()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        overlayWindow = OverlayWindow(this)
        notificationManager = getSystemService(NotificationManager::class.java)
        displayManager = getSystemService(DisplayManager::class.java)
        screenInteractive = getSystemService(PowerManager::class.java).isInteractive

        createNotificationChannel()
        registerScreenReceiver()
        displayManager.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))

        val settingsStore = OverlaySettingsStore(this)
        serviceScope.launch {
            settingsStore.settings.collect { settings ->
                overlayWindow.setDisplayAreaPercent(settings.displayAreaPercent)
                overlayWindow.setOpacityPercent(settings.opacityPercent)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                if (channelLogin == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                togglePause()
                return START_STICKY
            }
            ACTION_START, null -> {
                val newChannel = intent?.getStringExtra(EXTRA_CHANNEL)
                if (newChannel.isNullOrBlank()) {
                    if (channelLogin == null) {
                        stopSelf()
                        return START_NOT_STICKY
                    }
                    ensureStarted()
                } else {
                    startOrSwitchChannel(newChannel)
                }
                return START_STICKY
            }
            else -> {
                if (channelLogin == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                ensureStarted()
                return START_STICKY
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlayWindow.onDisplayChanged()
    }

    override fun onDestroy() {
        // TODO(P4): チャンネル接続を停止し、受信したコメントの描画を止める。
        channelLogin = null
        paused = false
        serviceScope.cancel()
        overlayWindow.hide()
        unregisterReceiver(screenReceiver)
        displayManager.unregisterDisplayListener(displayListener)
        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        OverlayController.mutableState.value = OverlayState.Stopped
        super.onDestroy()
    }

    private fun startOrSwitchChannel(newChannel: String) {
        val previous = channelLogin
        val isSwitch = previous != null && previous != newChannel
        if (isSwitch) {
            // TODO(P4): 以前のチャンネル接続を停止してから新しい接続を開始する。
            Log.d(TAG, "Switching channel: $previous -> $newChannel")
        }
        channelLogin = newChannel
        paused = false
        // TODO(P4): チャンネル接続を開始し、受信したコメントを描画へつなぐ。
        ensureStarted()
    }

    private fun ensureStarted() {
        val channel = channelLogin ?: return
        if (!foregroundStarted) {
            startForegroundWithNotification(channel, paused)
        } else {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(channel, paused))
        }
        overlayWindow.show(channel)
        OverlayController.mutableState.value = OverlayState.Running(channel, paused)
    }

    private fun togglePause() {
        val channel = channelLogin ?: return
        paused = !paused
        if (paused) {
            overlayWindow.hide()
        } else {
            overlayWindow.show(channel)
        }
        if (foregroundStarted) {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(channel, paused))
        }
        OverlayController.mutableState.value = OverlayState.Running(channel, paused)
    }

    private fun setScreenInteractive(interactive: Boolean) {
        if (screenInteractive == interactive) return
        screenInteractive = interactive
        // TODO(P4): screenInteractive に合わせて描画ループを停止・再開する (受信は続ける)。
        Log.d(TAG, "Screen interactive: $interactive")
    }

    private fun startForegroundWithNotification(channelLogin: String, paused: Boolean) {
        val notification = buildNotification(channelLogin, paused)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        foregroundStarted = true
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            "オーバーレイ動作中",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "オーバーレイの動作中に表示される通知です"
            setSound(null, null)
            enableVibration(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(channelLogin: String, paused: Boolean): Notification {
        val toggleLabel = if (paused) "再開" else "一時停止"
        val toggleIcon = if (paused) {
            android.R.drawable.ic_media_play
        } else {
            android.R.drawable.ic_media_pause
        }
        val toggleIntent = PendingIntent.getService(
            this,
            REQUEST_CODE_TOGGLE_PAUSE,
            Intent(this, OverlayService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            REQUEST_CODE_STOP,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val contentText = if (paused) "$channelLogin (一時停止中)" else channelLogin
        return Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("Twitch コメントオーバーレイ")
            .setContentText(contentText)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, toggleIcon),
                    toggleLabel,
                    toggleIntent,
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                    "停止",
                    stopIntent,
                ).build(),
            )
            .build()
    }

    private fun registerScreenReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
        }
    }

    companion object {
        private const val TAG = "OverlayService"
        private const val NOTIFICATION_CHANNEL_ID = "overlay_status"
        private const val NOTIFICATION_ID = 1001
        private const val REQUEST_CODE_TOGGLE_PAUSE = 1002
        private const val REQUEST_CODE_STOP = 1003

        internal const val ACTION_START = "io.github.zaochuan5854.twitchoverlay.overlay.action.START"
        internal const val ACTION_TOGGLE_PAUSE = "io.github.zaochuan5854.twitchoverlay.overlay.action.TOGGLE_PAUSE"
        internal const val ACTION_STOP = "io.github.zaochuan5854.twitchoverlay.overlay.action.STOP"
        internal const val EXTRA_CHANNEL = "io.github.zaochuan5854.twitchoverlay.overlay.extra.CHANNEL"
    }
}
