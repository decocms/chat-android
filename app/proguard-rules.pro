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
