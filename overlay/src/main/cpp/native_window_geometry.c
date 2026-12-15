#include <jni.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>

JNIEXPORT jboolean JNICALL
Java_io_github_zaochuan5854_twitchoverlay_overlay_render_gl_NativeWindowGeometry_setBuffersGeometryNative(
        JNIEnv *env, jobject thiz, jobject surface, jint width, jint height) {
    (void) thiz;
    if (surface == NULL || width <= 0 || height <= 0) {
        return JNI_FALSE;
    }
    ANativeWindow *window = ANativeWindow_fromSurface(env, surface);
    if (window == NULL) {
        return JNI_FALSE;
    }
    // format 0 は既定のフォーマット (透過対応) のまま寸法だけを変える。
    int32_t result = ANativeWindow_setBuffersGeometry(window, (int32_t) width, (int32_t) height, 0);
    ANativeWindow_release(window);
    return result == 0 ? JNI_TRUE : JNI_FALSE;
}
