# R8 rules for the release build. The libraries bring their own consumer rules
# (kotlinx.serialization: @Serializable classes and their serializers; OkHttp/Okio;
# Coil 3; Compose; Navigation's @Serializable routes); what is here is ours.

# MCP apps (features/apps/AppFrame.kt): the page calls decoHost.post(json) on the
# bridge object by name. The default file keeps @JavascriptInterface methods too;
# this says it where the bridge lives.
-keepclassmembers class cx.deco.android.features.apps.AppWebView$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface

# Error text falls back to an exception's class name (e.message ?: javaClass.simpleName):
# keep the names readable instead of "a.b".
-keepnames class * extends java.lang.Throwable

# Readable stack traces in crash reports (the mapping file is attached to each release).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Calls (features/call): libwebrtc's native code finds org.webrtc classes, fields and
# methods by name over JNI (observers, stats, video frames, the audio module), and the
# webrtc-sdk AAR brings no consumer rules. Renaming or removing any of them crashes the
# call at its first native callback.
-keep class org.webrtc.** { *; }
# The same AAR ships org.jni_zero, the JNI glue libjingle_peerconnection_so looks up in
# JNI_OnLoad (org.jni_zero.JniZero). Without it the release build aborts the moment a
# call loads the native library: "ClassNotFoundException: org.jni_zero.JniZero".
-keep class org.jni_zero.** { *; }
-dontwarn org.jni_zero.**
-dontwarn org.webrtc.**

# Native code binds its Java side by name (RegisterNatives, FindClass, GetMethodID). A native
# method no Java code calls is still needed: -keepclasseswithmembernames only stopped renaming,
# so R8 removed such methods and RegisterNatives aborted the process. Keep them, and the classes
# in their signatures.
-keepclasseswithmembers,includedescriptorclasses class * { native <methods>; }

# Background blur (features/call BlurProcessor, ML Kit selfie segmentation): libxeno_native
# (MediaPipe) registers natives on com.google.android.gms.internal.mlkit_vision_mediapipe.zzhr
# and looks up classes across both packages by name. ML Kit's consumer rules don't cover R8's
# full mode: turning the camera on with blur aborted the release build with
# "register_natives.cc: Failed during native method registration".
-keep class com.google.android.gms.internal.mlkit_vision_mediapipe.** { *; }
-keep class com.google.mlkit.vision.mediapipe.** { *; }
