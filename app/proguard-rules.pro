# =============================================================================
# Zoya Assistant — R8 Obfuscation, Shrinking & Anti-Reverse-Engineering Rules
# =============================================================================

# Flatten obfuscated packages into a single compact package to hinder decompilation
-repackageclasses 'z'
-allowaccessmodification
-optimizationpasses 3
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Strip debug/verbose/info logs in release builds so internal flows & prompts never leak to logcat
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Keep Kotlinx Serialization models & generated serializers
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-dontwarn kotlinx.serialization.json.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.**$$serializer { *; }
-keepclassmembers class com.example.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Android Manifest entry points (Activities, Services, Receivers)
-keep public class com.example.MainActivity { *; }
-keep public class com.example.ZoyaForegroundService { *; }
-keep public class com.example.accessibility.ZoyaAccessibilityService { *; }
-keep public class com.example.notifications.ZoyaNotificationReaderService { *; }
-keep public class com.example.security.ZoyaDeviceAdminReceiver { *; }
-keep public class com.example.screenshare.ScreenSharePermissionActivity { *; }

# Keep OkHttp / Okio & Kotlin Coroutines runtime internals cleanly
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# Keep CameraX internals used by Zoya Vision & Intruder Guard
-keep class androidx.camera.** { *; }
-dontwarn androidx.camera.**
