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
import android.util.TypedValue
import android.view.Display
import androidx.lifecycle.LifecycleService
import io.github.zaochuan5854.twitchoverlay.overlay.engine.CommentOverlayEngine
import io.github.zaochuan5854.twitchoverlay.overlay.engine.FramePacing
import io.github.zaochuan5854.twitchoverlay.overlay.engine.SyntheticCommentSource
import io.github.zaochuan5854.twitchoverlay.overlay.render.CommentRenderer
import io.github.zaochuan5854.twitchoverlay.overlay.render.DefaultCommentRasterizer
import io.github.zaochuan5854.twitchoverlay.overlay.render.RendererKind
import io.github.zaochuan5854.twitchoverlay.overlay.render.canvas.CanvasCommentRenderer
import io.github.zaochuan5854.twitchoverlay.overlay.render.gl.GlCommentRenderer
import io.github.zaochuan5854.twitchoverlay.twitch.chat.ChatEvent
import io.github.zaochuan5854.twitchoverlay.twitch.chat.ChatMessage
import io.github.zaochuan5854.twitchoverlay.twitch.chat.TwitchChatClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch

/**
 * オーバーレイの前面サービス。
 *
 * チャットの受信 (またはデバッグ用の擬似コメント) を [CommentOverlayEngine] につなぎ、
 * 描画の View をオーバーレイウィンドウに表示する。通知からの一時停止・停止も担当する。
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
    private var accessibilityService: OverlayAccessibilityService? = null

    private lateinit var rasterizer: DefaultCommentRasterizer
    private lateinit var chatClient: TwitchChatClient
    private var settings: OverlaySettings = OverlaySettings()
    private var renderer: CommentRenderer? = null
    private var rendererKind: RendererKind? = null
    private var engine: CommentOverlayEngine? = null
    private var pacing: FramePacing? = null
    private var enginePacing: FramePacing? = null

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

        rasterizer = DefaultCommentRasterizer(this, OverlayNetwork.okHttpClient)
        chatClient = TwitchChatClient(OverlayNetwork.okHttpClient)

        val settingsStore = OverlaySettingsStore(this)
        serviceScope.launch {
            settingsStore.settings.collect { newSettings ->
                settings = newSettings
                overlayWindow.setDisplayAreaPercent(newSettings.displayAreaPercent)
                overlayWindow.setOpacityPercent(newSettings.opacityPercent)
                engine?.updateSettings(newSettings)
            }
        }
        serviceScope.launch {
            OverlayAccessibilityState.service.collect { service ->
                onAccessibilityServiceChanged(service)
            }
        }
    }

    /**
     * 互換モード (アクセシビリティサービス) の接続状態が変わったら、ウィンドウを適切な種類に
     * 切り替える。表示中ならエンジンとレンダラはそのままに、新しいウィンドウへ View / Surface を
     * 付け直す。
     */
    private fun onAccessibilityServiceChanged(service: OverlayAccessibilityService?) {
        if (accessibilityService === service) return
        accessibilityService = service
        val wasAttached = overlayWindow.isAttached
        overlayWindow.setAccessibilityHost(service)
        Log.i(TAG, "Accessibility overlay mode: ${service != null}")
        if (wasAttached && !paused) {
            showRenderer()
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
                    val kind = intent.getStringExtra(EXTRA_RENDERER)
                        ?.let { name -> RendererKind.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
                        ?: DEFAULT_RENDERER
                    val syntheticRate = intent.getDoubleExtra(EXTRA_SYNTHETIC_RATE, 0.0)
                    val requestedPacing = intent.getStringExtra(EXTRA_PACING)
                        ?.let { name -> FramePacing.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
                    startOrSwitchChannel(newChannel, kind, syntheticRate, requestedPacing)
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
        channelLogin = null
        paused = false
        serviceScope.cancel()
        releaseEngine()
        unregisterReceiver(screenReceiver)
        displayManager.unregisterDisplayListener(displayListener)
        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        OverlayController.mutableState.value = OverlayState.Stopped
        super.onDestroy()
    }

    private fun startOrSwitchChannel(
        newChannel: String,
        kind: RendererKind,
        syntheticRate: Double,
        requestedPacing: FramePacing?,
    ) {
        pacing = requestedPacing
        Log.d(
            TAG,
            "Start: channel=$newChannel renderer=$kind syntheticRate=$syntheticRate " +
                "pacing=${requestedPacing ?: DEFAULT_PACING}",
        )
        channelLogin = newChannel
        paused = false
        val engine = ensureEngine(kind)
        engine.start(commentSource(newChannel, syntheticRate))
        ensureStarted()
    }

    /** コメントの供給元。[syntheticRate] > 0 なら擬似コメント (計測用)、それ以外は実際のチャット。 */
    private fun commentSource(channel: String, syntheticRate: Double): Flow<ChatMessage> =
        if (syntheticRate > 0.0) {
            SyntheticCommentSource().messages(syntheticRate)
        } else {
            chatClient.events(channel).mapNotNull { event ->
                when (event) {
                    is ChatEvent.Message -> event.message
                    ChatEvent.Connected -> {
                        Log.d(TAG, "Chat connected: $channel")
                        null
                    }
                    is ChatEvent.Disconnected -> {
                        Log.d(TAG, "Chat disconnected: $channel", event.cause)
                        null
                    }
                }
            }
        }

    /** [kind] の描画でエンジンを用意する。描画方式やフレームタイミング方式が変わったら作り直す。 */
    private fun ensureEngine(kind: RendererKind): CommentOverlayEngine {
        val effectivePacing = pacing ?: DEFAULT_PACING
        val current = engine
        if (current != null && rendererKind == kind && enginePacing == effectivePacing) return current
        releaseEngine()
        val newRenderer = when (kind) {
            RendererKind.GL -> GlCommentRenderer(this)
            RendererKind.CANVAS -> CanvasCommentRenderer(this)
        }
        val spToPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics)
        val newEngine = CommentOverlayEngine(newRenderer, rasterizer, spToPx, effectivePacing)
        newEngine.updateSettings(settings)
        renderer = newRenderer
        rendererKind = kind
        enginePacing = effectivePacing
        engine = newEngine
        return newEngine
    }

    private fun releaseEngine() {
        engine?.release()
        engine = null
        renderer = null
        rendererKind = null
        enginePacing = null
        overlayWindow.hide()
    }

    private fun ensureStarted() {
        val channel = channelLogin ?: return
        if (!foregroundStarted) {
            startForegroundWithNotification(channel, paused)
        } else {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(channel, paused))
        }
        if (!paused) showRenderer()
        updateRenderingEnabled()
        OverlayController.mutableState.value = OverlayState.Running(channel, paused)
    }

    private fun togglePause() {
        val channel = channelLogin ?: return
        paused = !paused
        if (paused) {
            updateRenderingEnabled()
            overlayWindow.hide()
        } else {
            showRenderer()
            updateRenderingEnabled()
        }
        if (foregroundStarted) {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(channel, paused))
        }
        OverlayController.mutableState.value = OverlayState.Running(channel, paused)
    }

    /** 表示中の描画方式の View をオーバーレイウィンドウに載せる。 */
    private fun showRenderer() {
        when (val current = renderer) {
            is GlCommentRenderer -> overlayWindow.showWithWindowSurface(
                current.view,
                current.surfaceCallback,
            )
            null -> Unit
            else -> overlayWindow.show(current.view)
        }
    }

    private fun setScreenInteractive(interactive: Boolean) {
        if (screenInteractive == interactive) return
        screenInteractive = interactive
        Log.d(TAG, "Screen interactive: $interactive")
        updateRenderingEnabled()
    }

    /** 一時停止中と画面オフの間は描画しない (流れているコメントは消え、届いたコメントは捨てる。受信は続ける)。 */
    private fun updateRenderingEnabled() {
        engine?.setRenderingEnabled(!paused && screenInteractive)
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
        internal const val EXTRA_RENDERER = "io.github.zaochuan5854.twitchoverlay.overlay.extra.RENDERER"
        internal const val EXTRA_SYNTHETIC_RATE = "io.github.zaochuan5854.twitchoverlay.overlay.extra.SYNTHETIC_RATE"
        internal const val EXTRA_PACING = "io.github.zaochuan5854.twitchoverlay.overlay.extra.PACING"

        /** 既定の描画方式 (OpenGL ES)。 */
        internal val DEFAULT_RENDERER = RendererKind.GL

        /** 既定のフレームタイミング方式。 */
        internal val DEFAULT_PACING = FramePacing.PRESENT
    }
}
