package io.github.zaochuan5854.twitchoverlay.overlay

import android.accessibilityservice.AccessibilityService
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.hardware.input.InputManager
import android.os.Build
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager

/**
 * オーバーレイウィンドウを管理する。
 *
 * 通常は `TYPE_APPLICATION_OVERLAY`、互換モード ([setAccessibilityHost]) では
 * アクセシビリティサービスの Context を使って `TYPE_ACCESSIBILITY_OVERLAY` にする。
 * どちらもフラグ (`FLAG_NOT_TOUCHABLE` など) は同じ。
 *
 * 幅は画面幅、高さは画面高さ × 表示範囲 %。画面サイズは [WindowManager.currentWindowMetrics] から取る。
 *
 * ウィンドウの付け方は 2 通り:
 * - [show]: 普通の View を [WindowManager.addView] で追加する (Canvas 版)。
 * - [showWithWindowSurface]: [Dialog] のウィンドウを作り、`Window.takeSurface` でウィンドウ自身の
 *   Surface を GL 版に渡す。別レイヤーの SurfaceView を作らないので入力ウィンドウは 1 枚だけになる。
 */
internal class OverlayWindow(context: Context) {
    private val appContext = context.applicationContext
    private val maxOverlayAlpha: Float = maximumOverlayAlpha(appContext)
    private var hostContext: Context = appContext
    private var windowManager: WindowManager = appContext.getSystemService(WindowManager::class.java)
    private var accessibilityMode: Boolean = false

    private var view: View? = null
    private var dialog: Dialog? = null
    private var dialogContent: View? = null

    /** WindowManager に追加されているトップの View (Dialog では DecorView)。 */
    private var attachedView: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var displayAreaPercent: Int = OverlaySettings().displayAreaPercent
    private var opacityPercent: Int = OverlaySettings().opacityPercent

    val isAttached: Boolean
        get() = attachedView != null

    /**
     * ウィンドウを追加するホストを切り替える。
     *
     * [service] が null なら通常の `TYPE_APPLICATION_OVERLAY` (アプリの Context)、
     * 非 null なら [service] の Context を使う `TYPE_ACCESSIBILITY_OVERLAY` になる。
     * 切り替え時に表示中なら、呼び出し側が改めて表示し直す前提で旧ウィンドウを隠す。
     */
    fun setAccessibilityHost(service: AccessibilityService?) {
        val newMode = service != null
        val newHost: Context = service ?: appContext
        if (accessibilityMode == newMode && hostContext === newHost) return
        if (isAttached) hide()
        accessibilityMode = newMode
        hostContext = newHost
        windowManager = newHost.getSystemService(WindowManager::class.java)
    }

    /**
     * [content] (描画の View) をウィンドウとして表示する。同じ View を表示中なら何もしない。
     * 別の View を表示中なら差し替える。
     */
    fun show(content: View) {
        val existing = view
        if (existing === content && dialog == null) return
        if (isAttached) hide()
        val (width, height) = currentGeometry()
        val layoutParams = createLayoutParams(width, height)
        try {
            windowManager.addView(content, layoutParams)
            view = content
            attachedView = content
            params = layoutParams
        } catch (e: RuntimeException) {
            Log.e(TAG, "Failed to add overlay window", e)
        }
    }

    /**
     * [content] をコンテンツに持つ [Dialog] のウィンドウを表示し、そのウィンドウ自身の Surface を
     * [callback] に渡す。同じ [content] を表示中なら何もしない。
     */
    fun showWithWindowSurface(content: View, callback: SurfaceHolder.Callback2) {
        if (dialog != null && dialogContent === content) return
        if (isAttached) hide()
        val (width, height) = currentGeometry()
        val layoutParams = createLayoutParams(width, height)
        // 前の Dialog を dismiss してもコンテンツ View の親は外れないので、差し替え前に外す。
        detachFromParent(content)
        val dialogContext = ContextThemeWrapper(hostContext, R.style.Theme_OverlayWindow)
        val newDialog = Dialog(dialogContext, R.style.Theme_OverlayWindow)
        try {
            val window = newDialog.window
                ?: throw IllegalStateException("Dialog has no window")
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setAttributes(layoutParams)
            window.takeSurface(callback)
            newDialog.setContentView(
                content,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            newDialog.show()
            dialog = newDialog
            dialogContent = content
            attachedView = window.decorView
            params = window.attributes
        } catch (e: RuntimeException) {
            Log.e(TAG, "Failed to add overlay window surface", e)
            try {
                newDialog.dismiss()
            } catch (dismissError: RuntimeException) {
                Log.w(TAG, "Failed to dismiss broken overlay dialog", dismissError)
            }
            detachFromParent(content)
        }
    }

    /** ウィンドウを非表示にする (一時停止中)。 */
    fun hide() {
        val existingDialog = dialog
        val existingContent = dialogContent
        val existingView = view
        dialog = null
        dialogContent = null
        view = null
        attachedView = null
        params = null
        if (existingDialog != null) {
            try {
                existingDialog.dismiss()
            } catch (e: RuntimeException) {
                Log.e(TAG, "Failed to dismiss overlay window", e)
            }
            existingContent?.let(::detachFromParent)
        } else if (existingView != null) {
            try {
                windowManager.removeViewImmediate(existingView)
            } catch (e: RuntimeException) {
                Log.e(TAG, "Failed to remove overlay window", e)
            }
        }
    }

    private fun detachFromParent(view: View) {
        val parent = view.parent as? ViewGroup ?: return
        parent.removeView(view)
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
        val existing = attachedView ?: return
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
        val existing = attachedView ?: return
        val layoutParams = params ?: return
        val alpha = overlayWindowAlpha(maxOverlayAlpha, opacityPercent, accessibilityMode)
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
            if (accessibilityMode) {
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            } else {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            },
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
            alpha = overlayWindowAlpha(maxOverlayAlpha, opacityPercent, accessibilityMode)
            dimAmount = 0f
            windowAnimations = 0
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
 * 通常モードでは上限は 0〜1 に、不透明度は [OverlaySettings.OPACITY_RANGE] に丸める。
 * 実際の alpha は「上限 × 不透明度」になる。
 * [accessibilityMode] が true のときは信頼できるオーバーレイ
 * (`TYPE_ACCESSIBILITY_OVERLAY`) なので上限を 1 とする。
 */
internal fun overlayWindowAlpha(
    maxObscuringOpacity: Float,
    opacityPercent: Int,
    accessibilityMode: Boolean = false,
): Float {
    val max = if (accessibilityMode) 1f else maxObscuringOpacity.coerceIn(0f, 1f)
    val percent = opacityPercent.coerceIn(OverlaySettings.OPACITY_RANGE)
    return max * percent / 100f
}
