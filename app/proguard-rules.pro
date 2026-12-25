-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes *Annotation*
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class com.wyzro.cassandra.** {
    *** Companion;
}
-keepclasseswithmembers class com.wyzro.cassandra.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.yausername.youtubedl_android.** { *; }
-keep class com.yausername.ffmpeg.** { *; }
-keep class com.yausername.aria2c.** { *; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.tukaani.xz.**
