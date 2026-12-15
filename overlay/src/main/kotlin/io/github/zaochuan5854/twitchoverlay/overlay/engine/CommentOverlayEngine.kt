package io.github.zaochuan5854.twitchoverlay.overlay.engine

import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Choreographer
import android.view.Display
import android.view.View
import io.github.zaochuan5854.twitchoverlay.danmaku.DanmakuField
import io.github.zaochuan5854.twitchoverlay.danmaku.FieldConfig
import io.github.zaochuan5854.twitchoverlay.overlay.OverlaySettings
import io.github.zaochuan5854.twitchoverlay.overlay.render.CommentMotion
import io.github.zaochuan5854.twitchoverlay.overlay.render.CommentRasterizer
import io.github.zaochuan5854.twitchoverlay.overlay.render.CommentRenderer
import io.github.zaochuan5854.twitchoverlay.overlay.render.CommentStyle
import io.github.zaochuan5854.twitchoverlay.overlay.render.RasterizedComment
import io.github.zaochuan5854.twitchoverlay.twitch.chat.ChatMessage
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 受信したコメントをビットマップ化し、配置計算 (danmaku-core) を経て描画するエンジン。
 *
 * スレッド:
 * - 公開メソッドはすべてメインスレッドから呼ばれる。
 * - [CommentRenderer] のメソッドと [DanmakuField] の操作は、専用の [HandlerThread] (エンジンスレッド) だけで行う。
 * - 供給元の Flow の収集とビットマップ化は、1 本のワーカー
 *   (`Dispatchers.Default.limitedParallelism(1)`) で順番に行う。
 * - 描画ループはエンジンスレッドで [Choreographer] のフレームコールバックを受けて回す。
 *   アクティブなコメントが 0 件になったら次のコールバックを登録せず止める。
 * - 設定 fps が画面のリフレッシュレートより低いときは、描かない vsync を飛ばすため、
 *   次のコールバックを [Choreographer.postFrameCallbackDelayed] で次に描く vsync の手前まで遅らせる。
 *   画面のリフレッシュレートは変えず、描かない vsync のフレーム処理 (Choreographer のコールバックと
 *   vsync の要求) を減らす。vsync 周期が取れないときや fps ≥ リフレッシュレートのときは今までどおり。
 */
class CommentOverlayEngine(
    private val renderer: CommentRenderer,
    private val rasterizer: CommentRasterizer,
    /** sp → px の換算に使う scaledDensity 相当の値。 */
    private val density: Float,
) {
    // --- 複数スレッドから読む状態 ---
    @Volatile private var released = false
    @Volatile private var renderingEnabled = true
    @Volatile private var currentSettings: OverlaySettings = OverlaySettings().coerced()

    /** アクティブなコメント数。ワーカーがビットマップ化前に読む。 */
    @Volatile private var activeCount = 0

    /** start / stopSource ごとに増やし、古い供給元から届いた結果を捨てる。 */
    private val activeGeneration = AtomicLong(0L)

    // --- メインスレッドで作る・触るもの ---
    private val view: View = renderer.view
    private val engineThread = HandlerThread(THREAD_NAME).apply { start() }
    private val engineHandler = Handler(engineThread.looper)
    private val engineScope = CoroutineScope(SupervisorJob())
    private val workerDispatcher = Dispatchers.Default.limitedParallelism(1)
    private var sourceJob: Job? = null

    /**
     * [CommentRasterizer] は同時に呼べない (Paint などを使い回す) 。rasterize はエモート取得で suspend し、
     * その間に start() で置き換えた新しい供給元が同じワーカーで動き出すことがあるため、排他する。
     */
    private val rasterizeMutex = Mutex()
    private var lastLayoutWidth = -1
    private var lastLayoutHeight = -1

    // --- エンジンスレッドだけが読み書きする状態 ---
    private var choreographer: Choreographer? = null
    private val field = DanmakuField(
        capacity = MAX_CAPACITY,
        config = FieldConfig(1f, 1f, currentSettings.durationSec.toDouble()),
    )
    private var hasValidSize = false
    private var fieldWidthPx = 0
    private var fieldHeightPx = 0
    private var appliedDurationSec = currentSettings.durationSec
    private var appliedFps = currentSettings.fps
    private var appliedVsyncPeriodNanos = 0L
    private var frameLoopRunning = false
    private var lastDrawnFrameTimeNanos = EngineMath.NO_PREVIOUS_FRAME_NANOS

    private val frameCallback = Choreographer.FrameCallback { frameTimeNanos ->
        onFrame(frameTimeNanos)
    }

    private val layoutChangeListener = View.OnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
        val width = right - left
        val height = bottom - top
        if (width == lastLayoutWidth && height == lastLayoutHeight) return@OnLayoutChangeListener
        lastLayoutWidth = width
        lastLayoutHeight = height
        postOnEngine { onViewSizeChanged(width, height) }
    }

    /** 表示中ディスプレイ (既定ディスプレイ) のリフレッシュレートをメインスレッドで読むためのもの。 */
    private val displayManager: DisplayManager? = view.context.getSystemService(DisplayManager::class.java)
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) updateRefreshRate()
        }
    }

    init {
        field.onEvicted = { slot -> onSlotEvicted(slot) }
        engineHandler.post { initializeOnEngine() }

        val initialWidth = view.width
        val initialHeight = view.height
        lastLayoutWidth = initialWidth
        lastLayoutHeight = initialHeight
        if (initialWidth > 0 && initialHeight > 0) {
            postOnEngine { onViewSizeChanged(initialWidth, initialHeight) }
        }
        view.addOnLayoutChangeListener(layoutChangeListener)

        displayManager?.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        updateRefreshRate()
    }

    /**
     * コメントの供給元を設定して受け付けを始める。
     * 既に供給元があれば止めて置き換える (流れているコメントは消さない)。
     */
    fun start(messages: Flow<ChatMessage>) {
        if (released) return
        cancelSource()
        val generation = activeGeneration.get()
        sourceJob = engineScope.launch(workerDispatcher) {
            try {
                messages
                    .buffer(BUFFER_CAPACITY, BufferOverflow.DROP_OLDEST)
                    .collect { message -> processMessage(message, generation) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Comment source failed", e)
            }
        }
    }

    /** 供給元を止める。流れているコメントは消さない。 */
    fun stopSource() {
        if (released) return
        cancelSource()
    }

    /**
     * 設定を反映する。流れる時間・fps・文字サイズ・色・エモート表示・最大同時表示数が対象。
     * 変更後に届いたコメントから反映し、流れているコメントはそのまま流す。
     */
    fun updateSettings(settings: OverlaySettings) {
        if (released) return
        currentSettings = settings.coerced()
        postOnEngine { applySettingsOnEngine() }
    }

    /**
     * false (一時停止中・画面オフ) なら描画ループを止め、流れているコメントを全部消す。
     * false の間は届いたコメントをビットマップ化せずに捨てる。true で受け付けを再開する。
     */
    fun setRenderingEnabled(enabled: Boolean) {
        if (released) return
        if (renderingEnabled == enabled) return
        renderingEnabled = enabled
        if (!enabled) {
            engineHandler.post {
                if (released) return@post
                stopFrameLoop()
                field.clear()
                activeCount = 0
                renderer.clear()
            }
        }
    }

    /** すべて止めて [CommentRenderer.release] を呼び、エンジンスレッドを終了する。 */
    fun release() {
        if (released) return
        released = true
        renderingEnabled = false
        cancelSource()
        engineScope.cancel()
        view.removeOnLayoutChangeListener(layoutChangeListener)
        displayManager?.unregisterDisplayListener(displayListener)
        engineHandler.post {
            stopFrameLoop()
            field.clear()
            activeCount = 0
            try {
                renderer.release()
            } finally {
                Looper.myLooper()?.quitSafely()
            }
        }
    }

    private fun postOnEngine(action: () -> Unit) {
        if (released) return
        engineHandler.post {
            if (!released) action()
        }
    }

    private fun cancelSource() {
        activeGeneration.incrementAndGet()
        sourceJob?.cancel()
        sourceJob = null
    }

    /**
     * 表示中ディスプレイのリフレッシュレートをメインスレッドで読み、エンジンスレッドへ渡す。
     * 画面のモードは変えない (読むだけ)。取れないときは 0 (不明) を渡し、ペーシングしない。
     */
    private fun updateRefreshRate() {
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY) ?: view.display
        val refreshRateHz = display?.mode?.refreshRate ?: 0f
        postOnEngine { appliedVsyncPeriodNanos = EngineMath.vsyncPeriodNanos(refreshRateHz) }
    }

    // --- ワーカースレッド ---

    private suspend fun processMessage(message: ChatMessage, generation: Long) {
        val settings = currentSettings
        if (!renderingEnabled || released || generation != activeGeneration.get()) return
        if (activeCount >= settings.maxComments) return

        val style = CommentStyle(
            textSizePx = EngineMath.spToPx(settings.textSizeSp, density),
            textColorArgb = settings.textColorArgb,
            outlineColorArgb = settings.outlineColorArgb,
            showEmotes = settings.showEmotes,
        )
        val comment: RasterizedComment = try {
            rasterizeMutex.withLock { rasterizer.rasterize(message, style) } ?: return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to rasterize comment", e)
            return
        }

        if (!currentCoroutineContext().isActive ||
            !renderingEnabled ||
            released ||
            generation != activeGeneration.get()
        ) {
            recycleTextBitmap(comment)
            return
        }

        val posted = engineHandler.post {
            onCommentReady(generation, comment)
        }
        if (!posted) {
            recycleTextBitmap(comment)
        }
    }

    /** コメントを捨てる。textBitmap だけを解放し、エモート画像はキャッシュと共有なので触らない。 */
    private fun recycleTextBitmap(comment: RasterizedComment) {
        comment.textBitmap?.recycle()
    }

    // --- エンジンスレッド ---

    private fun initializeOnEngine() {
        choreographer = Choreographer.getInstance()
        appliedDurationSec = currentSettings.durationSec
        appliedFps = currentSettings.fps
        renderer.setFrameRate(appliedFps)
    }

    private fun applySettingsOnEngine() {
        val settings = currentSettings
        if (settings.durationSec != appliedDurationSec) {
            appliedDurationSec = settings.durationSec
            if (hasValidSize) {
                field.updateConfig(
                    FieldConfig(
                        widthPx = fieldWidthPx.toFloat(),
                        heightPx = fieldHeightPx.toFloat(),
                        durationSec = settings.durationSec.toDouble(),
                    ),
                )
            }
        }
        if (settings.fps != appliedFps) {
            appliedFps = settings.fps
            renderer.setFrameRate(settings.fps)
        }
    }

    private fun onViewSizeChanged(width: Int, height: Int) {
        val valid = width > 0 && height > 0
        if (valid == hasValidSize && (!valid || (width == fieldWidthPx && height == fieldHeightPx))) return

        if (hasValidSize || field.activeCount > 0) {
            // 画面回転などでサイズが変わったら、流れているコメントをすべて消す。
            stopFrameLoop()
            field.clear()
            activeCount = 0
            renderer.clear()
        }
        hasValidSize = valid
        fieldWidthPx = width
        fieldHeightPx = height
        if (valid) {
            val settings = currentSettings
            appliedDurationSec = settings.durationSec
            field.updateConfig(
                FieldConfig(
                    widthPx = width.toFloat(),
                    heightPx = height.toFloat(),
                    durationSec = settings.durationSec.toDouble(),
                ),
            )
        }
    }

    private fun onCommentReady(generation: Long, comment: RasterizedComment) {
        if (released || !renderingEnabled || generation != activeGeneration.get() || !hasValidSize) {
            recycleTextBitmap(comment)
            return
        }
        val nowSec = EngineMath.nanosToSeconds(System.nanoTime())
        field.evictExpired(nowSec)
        activeCount = field.activeCount
        if (activeCount >= currentSettings.maxComments) {
            recycleTextBitmap(comment)
            return
        }
        val slot = field.place(nowSec, comment.width.toFloat(), comment.height.toFloat())
        if (slot == null) {
            recycleTextBitmap(comment)
            return
        }
        activeCount = field.activeCount
        val motion = CommentMotion(
            startSec = field.startSecOf(slot),
            startX = field.startXOf(slot),
            speedPxPerSec = field.speedOf(slot),
            y = field.yOf(slot),
        )
        renderer.addComment(slot, comment, motion)
        if (!frameLoopRunning) {
            startFrameLoop()
        }
    }

    private fun onSlotEvicted(slot: Int) {
        renderer.removeComment(slot)
        activeCount = field.activeCount
    }

    private fun startFrameLoop() {
        if (frameLoopRunning || released || !renderingEnabled) return
        val choreographer = choreographer ?: return
        frameLoopRunning = true
        lastDrawnFrameTimeNanos = EngineMath.NO_PREVIOUS_FRAME_NANOS
        choreographer.postFrameCallback(frameCallback)
    }

    private fun stopFrameLoop() {
        if (!frameLoopRunning) return
        frameLoopRunning = false
        lastDrawnFrameTimeNanos = EngineMath.NO_PREVIOUS_FRAME_NANOS
        // 遅延して登録したコールバックもここで消える。
        choreographer?.removeFrameCallback(frameCallback)
    }

    /**
     * 次のフレームコールバックを登録する。
     * 設定 fps が画面のリフレッシュレートより低ければ、次に描く vsync の手前まで遅らせる
     * (vsync 周期が不明、または fps ≥ リフレッシュレートなら今までどおり毎 vsync)。
     */
    private fun postNextFrame(choreographer: Choreographer, fps: Int) {
        val delayMillis = EngineMath.framePacingDelayMillis(
            lastDrawnFrameTimeNanos = lastDrawnFrameTimeNanos,
            nowNanos = System.nanoTime(),
            fps = fps,
            vsyncPeriodNanos = appliedVsyncPeriodNanos,
        )
        if (delayMillis > 0) {
            choreographer.postFrameCallbackDelayed(frameCallback, delayMillis.toLong())
        } else {
            choreographer.postFrameCallback(frameCallback)
        }
    }

    private fun onFrame(frameTimeNanos: Long) {
        if (!frameLoopRunning || released) return
        val choreographer = choreographer
        if (!renderingEnabled || choreographer == null) {
            frameLoopRunning = false
            lastDrawnFrameTimeNanos = EngineMath.NO_PREVIOUS_FRAME_NANOS
            return
        }

        val settings = currentSettings
        if (!EngineMath.shouldDrawFrame(lastDrawnFrameTimeNanos, frameTimeNanos, settings.fps)) {
            // 早く起きすぎた (遅延登録が狙った vsync より前に来た) ときの安全策。
            // 描かずに、最後に描いたフレームを基準に置き直す。
            postNextFrame(choreographer, settings.fps)
            return
        }

        lastDrawnFrameTimeNanos = frameTimeNanos
        val nowSec = EngineMath.nanosToSeconds(frameTimeNanos)
        field.evictExpired(nowSec)
        activeCount = field.activeCount
        renderer.drawFrame(frameTimeNanos)

        if (field.activeCount == 0) {
            // 最後のフレームを描いたら、次のコールバックを登録せずループを止める。
            frameLoopRunning = false
            lastDrawnFrameTimeNanos = EngineMath.NO_PREVIOUS_FRAME_NANOS
            return
        }
        if (renderingEnabled && !released) {
            postNextFrame(choreographer, settings.fps)
        } else {
            frameLoopRunning = false
            lastDrawnFrameTimeNanos = EngineMath.NO_PREVIOUS_FRAME_NANOS
        }
    }

    private companion object {
        const val TAG = "CommentOverlayEngine"
        const val THREAD_NAME = "CommentOverlayEngine"

        /** [DanmakuField] の容量。最大同時表示数はエンジン側で別途制限する。 */
        const val MAX_CAPACITY = 300

        /** 供給元のバッファ。溢れたら古いコメントを捨てる。 */
        const val BUFFER_CAPACITY = 64
    }
}
