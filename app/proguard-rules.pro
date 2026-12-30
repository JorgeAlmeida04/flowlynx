# Keep rules for Flowlynx R8 optimization (startup & APK size reduction).

# Mozilla GeckoView JNI / native callbacks and IPC services.
-keep class org.mozilla.** { *; }
-dontwarn org.mozilla.**

# Room database & generated implementations.
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# AndroidX / Jetpack Compose / Fragment entry points instantiated via reflection.
# Keep only component constructors so R8 can shrink, inline, and optimize private members.
-keep class com.flowlynx.FlowlynxApp { <init>(); }
-keep class com.flowlynx.MainActivity { <init>(); }
-keep class com.flowlynx.browser.toolbar.ToolbarFragment { <init>(); }
-keep class * extends androidx.fragment.app.Fragment { <init>(); }
-keep class * extends androidx.fragment.app.DialogFragment { <init>(); }

# Kotlin Coroutines / DataStore reflection safety.
-dontwarn kotlinx.coroutines.**
-dontwarn androidx.datastore.**
