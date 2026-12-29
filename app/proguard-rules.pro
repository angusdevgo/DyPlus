# Keep Kotlinx Serialization models & generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.angus.dylite.core.model.**$$serializer { *; }
-keepclassmembers class com.angus.dylite.core.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.angus.dylite.core.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.angus.dylite.core.model.** { *; }

# Keep WebView @JavascriptInterface callbacks
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep OkHttp / Kotlin coroutines internals safely
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Media3 / ExoPlayer
-keep class androidx.media3.ui.PlayerView { *; }
-keep class androidx.media3.ui.AspectRatioFrameLayout { *; }

# Keep QuickJS JNI classes & members accessed from libquickjs-android-wrapper.so
-keep class com.whl.quickjs.** { *; }
-dontwarn com.whl.quickjs.**
