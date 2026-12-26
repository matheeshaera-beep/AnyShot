# Full R8 release shrinking rules for AnyShot
# Keep class/method names readable (open-source GPL app) to avoid AV/Play Protect obfuscation false positives
-dontobfuscate

# Keep Room database, migrations, DAOs, and FTS4 entities intact under R8
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep @androidx.room.Fts4 class *
-keep class com.anyshot.app.data.AppDatabase_Impl { *; }
-keep class com.anyshot.app.data.ScreenshotDao_Impl { *; }
-keep class com.anyshot.app.data.CollectionDao_Impl { *; }
-keep class com.anyshot.app.data.AppRuleDao_Impl { *; }

# Keep Application, Services, Receivers, Widget, and Activities referenced by Manifest
-keep class com.anyshot.app.ScreenshotApplication { *; }
-keep class com.anyshot.app.MainActivity { *; }
-keep class com.anyshot.app.ui.editor.EditorActivity { *; }
-keep class com.anyshot.app.service.** { *; }
-keep class com.anyshot.app.widget.** { *; }

# ML Kit unbundled Play Services text & barcode recognizers
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-keep class com.google.mlkit.** { *; }

# Biometric & ExifInterface
-keep class androidx.biometric.** { *; }
-dontwarn androidx.biometric.**

# Strip verbose debug logging calls in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Preserve Rust JNI bridge (libanyshot_jni.so)
-keep class com.anyshot.rust.AnyShotNative {
    public static <methods>;
    native <methods>;
}

# Keep LSPosed SystemUI screenshot hook and anonymous XC_MethodHook subclasses (loaded via assets/xposed_init)
-keep class com.anyshot.xposed.** { *; }
-dontwarn de.robv.android.xposed.**

# Keep Shizuku API & Provider
-keep class rikka.shizuku.** { *; }
-dontwarn rikka.shizuku.**
