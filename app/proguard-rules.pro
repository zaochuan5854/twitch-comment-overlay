# R8/ProGuard rules for release and benchmark builds.
#
# Consumer rules shipped in the AAR/JAR artifacts (OkHttp, DataStore, Coil,
# Compose, kotlinx.coroutines, kotlinx.serialization, androidx.startup) are
# applied by AGP. The rules below keep only reflection / service-loader entry
# points that are easy to break when R8 runs in full mode, and document why
# each one is needed. Do not keep whole app packages: that would disable the
# optimizations the benchmark build is supposed to measure.

# --- Reflection attributes ---------------------------------------------------
# kotlinx.serialization and Compose inspect annotations and generic signatures.
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,AnnotationDefault

# --- Android manifest components ---------------------------------------------
# Application, Activity and Service classes (TwitchOverlayApp, MainActivity,
# OverlayService, benchmark-only OverlayDebugActivity) are instantiated by the
# framework by name. AGP's aapt_rules already emits an exact `-keep class
# <component> { <init>(); }` rule for every component in the merged manifest,
# so no additional app-package keep rule is needed here.

# --- OkHttp ----------------------------------------------------------------
# Optional TLS providers / annotations that OkHttp probes via Class.forName are
# not shipped on Android; silence missing-class warnings.
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.internal.platform.**

# PlatformInitializer is registered by class name in the manifest through
# androidx.startup. Keep its name and no-arg constructor.
-keep class okhttp3.internal.platform.PlatformInitializer {
    public <init>();
}

# The Twitch IRC client subclasses WebSocketListener. OkHttp invokes its
# callbacks from the reader/writer threads; keep the listener API and callback
# overrides so R8 class merging/renaming cannot drop the wiring.
-keep class okhttp3.WebSocketListener { *; }
-keepclassmembers class * extends okhttp3.WebSocketListener {
    public *;
}

# --- DataStore -------------------------------------------------------------
# Mirrors androidx.datastore consumer rules: NativeSharedCounter exposes a JNI
# method, and Preferences proto messages access fields by descriptor.
-keepclasseswithmembernames,includedescriptorclasses class androidx.datastore.core.NativeSharedCounter {
    native <methods>;
}
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# --- Coil 3 -----------------------------------------------------------------
# Mirrors the coil-core consumer rule: R8 9.0+ vertical class merging of
# GenericViewTarget into its subclasses drops super calls to Target's default
# methods and breaks image rendering.
-keep class * extends coil3.target.GenericViewTarget { *; }
-dontwarn coil3.PlatformContext

# --- kotlinx.coroutines ------------------------------------------------------
# Several coroutine state fields and kotlin.coroutines.SafeContinuation are
# updated via AtomicReferenceFieldUpdater, which requires field names to remain.
# AndroidDispatcherFactory / AndroidExceptionPreHandler are discovered through
# META-INF/services (ServiceLoader); keep the names and constructors.
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-keepclassmembers class kotlin.coroutines.SafeContinuation {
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
# Java ClassValue cache is unavailable on Android (guarded by a runtime check).
-dontwarn kotlinx.serialization.internal.ClassValueReferences

# --- Jetpack Compose ---------------------------------------------------------
# Compose ships consumer rules; these mirror the reflection-sensitive hooks so
# they stay covered if dependency rules change.
-keepclassmembers,allowshrinking,allowobfuscation class androidx.compose.runtime.** {
    static void throw*Exception(...);
    static void throw*ExceptionForNullCheck(...);
    static java.lang.Void throw*Exception(...);
    static java.lang.Void throw*ExceptionForNullCheck(...);
    static java.lang.String exceptionMessage*(...);
    java.lang.String exceptionMessage*(...);
    static void compose*RuntimeError(...);
    static java.lang.Void compose*RuntimeError(...);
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
