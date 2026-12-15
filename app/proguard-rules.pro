# R8/ProGuard rules for release and benchmark builds.
#
# Consumer rules shipped in the AAR/JAR artifacts (OkHttp, DataStore, Coil,
# Compose, kotlinx.coroutines, kotlinx.serialization) are still applied by AGP.
# The rules below keep the reflection / service-loader entry points that are
# easy to break when R8 runs in full mode, and document why they are needed.

# --- General / Kotlin / reflection -------------------------------------------
# Kotlin metadata and annotations are read by reflection (serialization,
# Compose tooling, libraries). EnclosingMethod/InnerClasses are used by
# reflective access to inner classes.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,AnnotationDefault

# --- Android manifest components ---------------------------------------------
# Application, Activity and Service classes are instantiated by the framework
# through AndroidManifest.xml. AGP generates keep rules for them, but keep the
# no-argument constructors explicit so R8 never strips them.
-keepclassmembers class io.github.zaochuan5854.twitchoverlay..* {
    public <init>();
}
-keepnames class io.github.zaochuan5854.twitchoverlay.TwitchOverlayApp
-keepnames class io.github.zaochuan5854.twitchoverlay.MainActivity
-keepnames class io.github.zaochuan5854.twitchoverlay.overlay.OverlayService

# --- OkHttp ----------------------------------------------------------------
# Optional platforms that OkHttp probes reflectively/at runtime. They are not
# on Android, so silence missing-class warnings.
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.internal.platform.**

# OkHttp's TLS socket adapters look up Android framework methods by name.
# Keep the platform/adaptor classes and their members so reflection resolves
# against the real class in release builds.
-keep class okhttp3.internal.platform.** { *; }
-keep class okhttp3.internal.platform.android.** { *; }
# The WebSocket listener is called back from OkHttp's reader/writer threads.
-keep class okhttp3.WebSocketListener { *; }
-keepclassmembers class * extends okhttp3.WebSocketListener {
    public *;
}

# --- DataStore -------------------------------------------------------------
# DataStore Preferences loads the preference key/Storage via generated code,
# and NativeSharedCounter exposes a JNI method.
-keepclasseswithmembernames,includedescriptorclasses class androidx.datastore.core.NativeSharedCounter {
    native <methods>;
}
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# --- Coil 3 -----------------------------------------------------------------
# Coil calls into target subclasses; its consumer rules note that R8 9.0+
# vertical class merging on GenericViewTarget breaks image rendering.
-keep class * extends coil3.target.GenericViewTarget { *; }
-dontwarn coil3.PlatformContext

# --- kotlinx.coroutines ------------------------------------------------------
# Several coroutine state fields are updated via AtomicReferenceFieldUpdater,
# which requires the field names to remain unchanged. The Main dispatcher and
# exception pre-handler are discovered through META-INF/services (ServiceLoader).
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-keep class kotlinx.coroutines.android.AndroidDispatcherFactory { *; }
-keep class kotlinx.coroutines.android.AndroidExceptionPreHandler { *; }
-keep class kotlinx.coroutines.internal.MainDispatcherFactory { *; }
-dontwarn kotlinx.coroutines.debug.**
-dontwarn java.lang.instrument.**
-dontwarn sun.misc.SignalHandler

# --- kotlinx.serialization ---------------------------------------------------
# The :twitch module uses @Serializable classes (GQL channel search). Generated
# serializers and named Companion objects are looked up reflectively.
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    static ** Companion;
    static **$* *;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers public class **$$serializer {
    private ** descriptor;
}
# Don't warn about the ClassValue cache that is not available on Android.
-dontwarn kotlinx.serialization.internal.ClassValueReferences

# --- Jetpack Compose ---------------------------------------------------------
# Compose ships consumer rules; keep the reflection-sensitive hooks here as well
# so they stay covered if the dependency rules change.
-keepclassmembers class androidx.compose.runtime.** {
    static void throw*Exception(...);
    static java.lang.Void throw*Exception(...);
}
-keep,allowobfuscation,allowshrinking class * extends androidx.compose.ui.node.ModifierNodeElement
-keepclassmembers class androidx.compose.ui.platform.ViewLayerContainer {
    protected void dispatchGetDisplayList();
}
-keepclassmembers class androidx.compose.ui.platform.AndroidComposeView {
    android.view.View findViewByAccessibilityIdTraversal(int);
}
-dontwarn android.view.RenderNode
-dontwarn android.view.DisplayListCanvas
-dontwarn android.view.HardwareCanvas
