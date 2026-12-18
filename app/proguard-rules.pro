# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.** { *; }

# Kotlin coroutines internals used reflectively on some devices
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
