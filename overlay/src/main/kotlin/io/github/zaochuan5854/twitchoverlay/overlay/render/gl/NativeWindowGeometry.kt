package io.github.zaochuan5854.twitchoverlay.overlay.render.gl

import android.util.Log
import android.view.Surface

/**
 * NDK の `ANativeWindow_setBuffersGeometry` で Surface の描画バッファの大きさを変える。
 *
 * `Window.takeSurface` で受け取った SurfaceHolder は `setFixedSize` が使えない
 * (`TakenSurfaceHolder` が UnsupportedOperationException を投げる) ため、ネイティブ側から
 * バッファの寸法だけを変える。表示側 (SurfaceFlinger) がウィンドウの大きさに拡大して合成する。
 */
internal object NativeWindowGeometry {
    private const val TAG = "NativeWindowGeometry"

    private val libraryLoaded: Boolean = try {
        System.loadLibrary("overlay_gl")
        true
    } catch (e: UnsatisfiedLinkError) {
        Log.w(TAG, "Failed to load overlay_gl library", e)
        false
    }

    /** バッファの寸法を [width] x [height] に変える。成功したら true。 */
    fun setBuffersGeometry(surface: Surface, width: Int, height: Int): Boolean {
        if (!libraryLoaded || width <= 0 || height <= 0) return false
        return try {
            setBuffersGeometryNative(surface, width, height)
        } catch (e: RuntimeException) {
            Log.w(TAG, "setBuffersGeometry failed", e)
            false
        }
    }

    private external fun setBuffersGeometryNative(surface: Surface, width: Int, height: Int): Boolean
}
