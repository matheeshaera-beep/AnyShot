# Full R8 release optimization rules for Screenshot Manager

# Keep Room database implementation and entities intact under aggressive R8 optimization
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep class com.example.data.AppDatabase_Impl { *; }
-keep class com.example.data.ScreenshotDao_Impl { *; }

# Keep Application class referenced by manifest
-keep class com.example.ScreenshotApplication { *; }

# Strip verbose debug logging calls in release builds for zero runtime overhead
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
