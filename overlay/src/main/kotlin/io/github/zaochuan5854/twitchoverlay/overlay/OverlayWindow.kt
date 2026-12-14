package io.github.zaochuan5854.twitchoverlay.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.input.InputManager
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.WindowManager

/**
 * `TYPE_APPLICATION_OVERLAY` の透過ウィンドウを管理する。
 *
 * 幅は画面幅、高さは画面高さ × 表示範囲 %。画面サイズは [WindowManager.currentWindowMetrics] から取る。
 */
internal class OverlayWindow(context: Context) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(WindowManager::class.java)
    private val maxOverlayAlpha: Float = maximumOverlayAlpha(appContext)

    private var view: OverlayPlaceholderView? = null
    private var params: WindowManager.LayoutParams? = null
    private var channelLogin: String = ""
    private var displayAreaPercent: Int = OverlaySettings().displayAreaPercent
    private var opacityPercent: Int = OverlaySettings().opacityPercent

    val isAttached: Boolean
        get() = view != null

    /** ウィンドウを表示する。表示中ならチャンネル名だけ更新する。 */
    fun show(channelLogin: String) {
        this.channelLogin = channelLogin
        val existing = view
        if (existing != null) {
            existing.channelLogin = channelLogin
            return
        }
        val (width, height) = currentGeometry()
        val layoutParams = createLayoutParams(width, height)
        val newView = OverlayPlaceholderView(appContext).apply {
            this.channelLogin = channelLogin
        }
        try {
            windowManager.addView(newView, layoutParams)
            view = newView
            params = layoutParams
        } catch (e: RuntimeException) {
            Log.e(TAG, "Failed to add overlay window", e)
        }
    }

    /** ウィンドウを非表示にする (一時停止中)。 */
    fun hide() {
        val existing = view ?: return
        view = null
        params = null
        try {
            windowManager.removeViewImmediate(existing)
        } catch (e: RuntimeException) {
            Log.e(TAG, "Failed to remove overlay window", e)
        }
    }

    /** 表示範囲 (%) を更新し、表示中なら高さを更新する。 */
    fun setDisplayAreaPercent(percent: Int) {
        if (displayAreaPercent == percent) return
        displayAreaPercent = percent
        updateGeometryIfAttached()
    }

    /** 不透明度 (%) を更新し、表示中ならウィンドウの alpha を更新する。 */
    fun setOpacityPercent(percent: Int) {
        if (opacityPercent == percent) return
        opacityPercent = percent
        updateAlphaIfAttached()
    }

    /** 画面回転や画面サイズ変更時に幅と高さを更新する。 */
    fun onDisplayChanged() {
        updateGeometryIfAttached()
    }

    private fun updateGeometryIfAttached() {
        val existing = view ?: return
        val layoutParams = params ?: return
        val (width, height) = currentGeometry()
        if (layoutParams.width == width && layoutParams.height == height) return
        layoutParams.width = width
        layoutParams.height = height
        try {
            windowManager.updateViewLayout(existing, layoutParams)
        } catch (e: RuntimeException) {
            Log.e(TAG, "Failed to update overlay window layout", e)
        }
    }

    private fun updateAlphaIfAttached() {
        val existing = view ?: return
        val layoutParams = params ?: return
        val alpha = overlayWindowAlpha(maxOverlayAlpha, opacityPercent)
        if (layoutParams.alpha == alpha) return
        layoutParams.alpha = alpha
        try {
            windowManager.updateViewLayout(existing, layoutParams)
        } catch (e: RuntimeException) {
            Log.e(TAG, "Failed to update overlay window layout", e)
        }
    }

    private fun currentGeometry(): Pair<Int, Int> {
        val bounds = windowManager.currentWindowMetrics.bounds
        val width = bounds.width()
        val height = OverlayGeometry.overlayHeightPx(bounds.height(), displayAreaPercent)
        return width to height
    }

    private fun createLayoutParams(width: Int, height: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            // システムバーやカットアウト領域にも描けるよう、指定した高さをシステムインセットで
            // 切り詰めない。
            fitInsetsTypes = 0
            alpha = overlayWindowAlpha(maxOverlayAlpha, opacityPercent)
        }

    private fun maximumOverlayAlpha(context: Context): Float {
        val maxObscuringOpacity = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch
        } else {
            // Android 12 未満では入力の遮蔽上限の概念がないため、Android 12 以降の既定値に合わせる。
            DEFAULT_MAX_OBSCURING_OPACITY
        }
        return maxObscuringOpacity.coerceIn(0f, 1f)
    }

    private companion object {
        const val TAG = "OverlayWindow"
        const val DEFAULT_MAX_OBSCURING_OPACITY = 0.8f
    }
}

/**
 * オーバーレイウィンドウの alpha を、入力遮蔽の上限と設定の不透明度 (%) から求める。
 *
 * 上限は 0〜1 に、不透明度は [OverlaySettings.OPACITY_RANGE] に丸める。
 * 実際の alpha は「上限 × 不透明度」になる。
 */
internal fun overlayWindowAlpha(maxObscuringOpacity: Float, opacityPercent: Int): Float {
    val max = maxObscuringOpacity.coerceIn(0f, 1f)
    val percent = opacityPercent.coerceIn(OverlaySettings.OPACITY_RANGE)
    return max * percent / 100f
}
