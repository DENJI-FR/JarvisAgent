# Keep AccessibilityService and Shizuku UserService entry points
-keep class com.jarvis.agent.service.JarvisAccessibilityService { *; }
-keep class com.jarvis.agent.service.ShellUserService { *; }
-keep interface com.jarvis.agent.IShellService { *; }
-keep class com.jarvis.agent.IShellService$* { *; }

# Keep kotlinx.serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.jarvis.agent.**$$serializer { *; }
-keepclassmembers class com.jarvis.agent.** {
    *** Companion;
}
-keepclasseswithmembers class com.jarvis.agent.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**

# Picovoice Porcupine
-keep class ai.picovoice.porcupine.** { *; }
