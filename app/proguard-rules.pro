# ProGuard / R8 rules for Simple Music (com.simpleopen.music)

# Keep Media3 FFmpeg audio decoder loaded via reflection by DefaultRenderersFactory
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-dontwarn androidx.media3.decoder.ffmpeg.**

# Keep Room entities & DAOs
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep @androidx.room.Dao class *

# Preserve Kotlin metadata for reflection/DI where required
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
