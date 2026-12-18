# Keep LibVLC JNI callbacks and native bridge classes intact
-keep class org.videolan.libvlc.** { *; }
-keep interface org.videolan.libvlc.** { *; }
-dontwarn org.videolan.libvlc.**

# Keep AndroidX MediaSession & Notification classes
-keep class androidx.media.** { *; }

# Strip debug/verbose/info logs in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
