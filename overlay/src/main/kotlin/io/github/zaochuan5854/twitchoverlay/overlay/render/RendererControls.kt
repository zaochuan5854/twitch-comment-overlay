package io.github.zaochuan5854.twitchoverlay.overlay.render

/**
 * `CommentRenderer` の公開インターフェースを変えずに、エンジンが GL 版だけの機能を制御するためのもの。
 * エンジンスレッドから呼ばれる。
 */
internal interface PresentationTimeRenderer {
    /** `EGL_ANDROID_presentation_time` で表示時刻を指定できるか。EGL 初期化後に確定する。 */
    val supportsPresentationTime: Boolean

    /** [presentationTimeNanos] に表示してほしい時刻として、その時刻のコメント位置で 1 フレーム描く。 */
    fun drawFrameAt(presentationTimeNanos: Long)
}

/** 描画バッファの解像度を切り替えられるレンダラ (GL 版のみ)。エンジンスレッドから呼ばれる。 */
internal interface LowResolutionRenderer {
    /** 低解像度描画 (0.75 倍のバッファ) を有効にするか。 */
    fun setLowResolution(enabled: Boolean)
}
