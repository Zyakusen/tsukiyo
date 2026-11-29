# Retrofit / Gson
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*
-keep class io.github.zyakusen.tsukiyo.data.model.** { *; }
-keep class io.github.zyakusen.tsukiyo.data.api.** { *; }

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Media3
-dontwarn com.google.errorprone.annotations.**

# --- Gson: local JSON caches persist field names on disk ---
# Renaming these fields would silently invalidate every user's existing cache,
# so the entry types keep their names and members.
-keep class io.github.zyakusen.tsukiyo.data.WorkCache$* { *; }
-keep class io.github.zyakusen.tsukiyo.data.MetadataCache$* { *; }
-keep class io.github.zyakusen.tsukiyo.data.HomeFeedCache$* { *; }

# Gson resolves type arguments through the generic signature of TypeToken subclasses
# (the `object : TypeToken<Entry>() {}` pattern used by the caches above).
-keep,allowobfuscation,allowshrinking class com.google.gson.reflect.TypeToken
-keep,allowobfuscation,allowshrinking class * extends com.google.gson.reflect.TypeToken

# WorkManager rebuilds queued work after process death by worker class name.
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# jaudiotagger picks readers/writers per format via reflection.
-keep class org.jaudiotagger.** { *; }
-dontwarn org.jaudiotagger.**
