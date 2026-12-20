# Keep TDLib JNI bindings
-keep class dev.g000sha256.tdl.** { *; }
-keepclassmembers class dev.g000sha256.tdl.** { *; }
-dontwarn dev.g000sha256.tdl.**

# Keep Google Cast OptionsProvider
-keep class com.teleflix.app.cast.CastOptionsProvider { *; }

# Keep kotlinx.serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.teleflix.app.data.tmdb.**$$serializer { *; }
-keepclassmembers class com.teleflix.app.data.tmdb.** {
    *** Companion;
}

# Keep Retrofit & OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-keepattributes Signature, Exceptions

# Keep Room entities & DAOs
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**
