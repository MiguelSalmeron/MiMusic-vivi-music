# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.kts.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

##──────────────────────────────────────────────────────────────────────────────
## 1. PoToken / WebView JS Interface
##──────────────────────────────────────────────────────────────────────────────
-keepclassmembers class com.music.vivi.utils.potoken.PoTokenWebView {
    @android.webkit.JavascriptInterface public *;
}
-keep class com.music.vivi.utils.potoken.** { *; }

# Keep coroutine continuation for WebView callbacks
-keepclassmembers class * {
    void resume(...);
    void resumeWithException(...);
}

##──────────────────────────────────────────────────────────────────────────────
## 2. Rhino JS Engine (YouTube signature/n-param deobfuscation)
##──────────────────────────────────────────────────────────────────────────────
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.javascript.engine.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.mozilla.javascript.tools.**
-dontwarn org.mozilla.javascript.JavaToJSONConverters
-keep class javax.script.** { *; }
-dontwarn javax.script.**
-keep class jdk.dynalink.** { *; }
-dontwarn jdk.dynalink.**

##──────────────────────────────────────────────────────────────────────────────
## 3. Kotlin Serialization
##──────────────────────────────────────────────────────────────────────────────
# Keep `Companion` object fields of serializable classes.
-if @kotlinx.serialization.Serializable class **
-keepclasseswithmembers class <1> {
    static <1>$Companion Companion;
}

# Keep `serializer()` on companion objects of serializable classes.
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclasseswithmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep `INSTANCE.serializer()` of serializable objects.
-if @kotlinx.serialization.Serializable class ** {
    public static ** INSTANCE;
}
-keepclasseswithmembers class <1> {
    public static <1> INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}

# @Serializable and @Polymorphic are used at runtime for polymorphic serialization.
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-keepattributes *Annotation*

##──────────────────────────────────────────────────────────────────────────────
## 4. Kotlin Reflection
##──────────────────────────────────────────────────────────────────────────────
-keep class kotlin.Metadata { *; }
-dontwarn kotlin.reflect.**

##──────────────────────────────────────────────────────────────────────────────
## 5. OkHttp / SSL / Logging
##──────────────────────────────────────────────────────────────────────────────
-dontwarn javax.servlet.ServletContainerInitializer
-dontwarn org.bouncycastle.jsse.BCSSLParameters
-dontwarn org.bouncycastle.jsse.BCSSLSocket
-dontwarn org.bouncycastle.jsse.provider.BouncyCastleJsseProvider
-dontwarn org.conscrypt.Conscrypt$Version
-dontwarn org.conscrypt.Conscrypt
-dontwarn org.conscrypt.ConscryptHostnameVerifier
-dontwarn org.openjsse.javax.net.ssl.SSLParameters
-dontwarn org.openjsse.javax.net.ssl.SSLSocket
-dontwarn org.openjsse.net.ssl.OpenJSSE
-dontwarn org.slf4j.impl.StaticLoggerBinder

##──────────────────────────────────────────────────────────────────────────────
## 6. NewPipe Extractor
##──────────────────────────────────────────────────────────────────────────────
-keep class org.schabi.newpipe.extractor.services.youtube.protos.** { *; }
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }

##──────────────────────────────────────────────────────────────────────────────
## 7. Logging — strip verbose logs in release
##──────────────────────────────────────────────────────────────────────────────
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
}

##──────────────────────────────────────────────────────────────────────────────
## 8. Java Beans (auto-generated dontwarn)
##──────────────────────────────────────────────────────────────────────────────
-dontwarn java.beans.BeanDescriptor
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor

##──────────────────────────────────────────────────────────────────────────────
## 10. Queue / Playback Persistence (Java ObjectOutputStream / ObjectInputStream)
##──────────────────────────────────────────────────────────────────────────────
-keep class com.music.vivi.models.PersistQueue { *; }
-keep class com.music.vivi.models.PersistPlayerState { *; }
-keep class com.music.vivi.models.QueueData { *; }
-keep class com.music.vivi.models.QueueData$* { *; }
-keep class com.music.vivi.models.QueueType { *; }
-keep class com.music.vivi.models.QueueType$* { *; }
-keep class com.music.vivi.models.MediaMetadata { *; }
-keep class com.music.vivi.models.MediaMetadata$* { *; }
-keep class com.music.vivi.playback.queues.** { *; }
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

##──────────────────────────────────────────────────────────────────────────────
## 11. UCrop
##──────────────────────────────────────────────────────────────────────────────
-dontwarn com.yalantis.ucrop**
-keep class com.yalantis.ucrop** { *; }
-keep interface com.yalantis.ucrop** { *; }

##──────────────────────────────────────────────────────────────────────────────
## 12. Google Cast
##──────────────────────────────────────────────────────────────────────────────
-keep class com.music.vivi.cast.** { *; }
-keep class com.google.android.gms.cast.** { *; }
-keep class androidx.mediarouter.** { *; }
-dontwarn com.google.re2j.**

##──────────────────────────────────────────────────────────────────────────────
## 13. Vibra Fingerprint (native JNI)
##──────────────────────────────────────────────────────────────────────────────
-keep class com.music.vivi.recognition.VibraSignature { *; }
-keepclassmembers class com.music.vivi.recognition.VibraSignature {
    native <methods>;
}

##──────────────────────────────────────────────────────────────────────────────
## 14. Ktor (consumer proguard rules in ktor-utils/serialization handle AtomicFU & engines)
##──────────────────────────────────────────────────────────────────────────────
-dontwarn io.ktor.**

##──────────────────────────────────────────────────────────────────────────────
## 15. Shazam Models (kotlinx.serialization only; allow shrinking unused members)
##──────────────────────────────────────────────────────────────────────────────
-keepclassmembers class com.music.shazamkit.models.** {
    *** Companion;
}
-keepclasseswithmembers class com.music.shazamkit.models.** {
    kotlinx.serialization.KSerializer serializer(...);
}

##──────────────────────────────────────────────────────────────────────────────
## 16. Listen Together (kotlinx.serialization only; allow shrinking unused members)
##──────────────────────────────────────────────────────────────────────────────
-keepclassmembers class com.music.vivi.listentogether.** {
    *** Companion;
}
-keepclasseswithmembers class com.music.vivi.listentogether.** {
    kotlinx.serialization.KSerializer serializer(...);
}

##──────────────────────────────────────────────────────────────────────────────
## 17. Haze (Kotlin/Compose library; no blanket keep needed)
##──────────────────────────────────────────────────────────────────────────────
-dontwarn dev.chrisbanes.haze.**

##──────────────────────────────────────────────────────────────────────────────
## 18. Coil 3 (consumer rules bundled; allow shrinking unused fetchers/decoders)
##──────────────────────────────────────────────────────────────────────────────
-dontwarn io.coil3.**

##──────────────────────────────────────────────────────────────────────────────
## 19. Media3 / ExoPlayer (consumer AAR proguard rules preserved; allow shrinking)
##──────────────────────────────────────────────────────────────────────────────
-dontwarn androidx.media3.**

##──────────────────────────────────────────────────────────────────────────────
## 20. Room — was MISSING
##──────────────────────────────────────────────────────────────────────────────
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Dao interface * { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Embedded class * { *; }
-dontwarn androidx.room.**

##──────────────────────────────────────────────────────────────────────────────
## 21. Hilt / Dagger — was MISSING
##──────────────────────────────────────────────────────────────────────────────
-keep class dagger.hilt.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.ActivityComponentManager { *; }
-keepclasseswithmembers class * {
    @dagger.hilt.android.AndroidEntryPoint *;
}
-keepclasseswithmembers class * {
    @javax.inject.Inject *;
}
-dontwarn dagger.**
-dontwarn javax.inject.**

##──────────────────────────────────────────────────────────────────────────────
## 22. Protobuf — was MISSING
##──────────────────────────────────────────────────────────────────────────────
-keep class com.google.protobuf.** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
}
-dontwarn com.google.protobuf.**

##──────────────────────────────────────────────────────────────────────────────
## 23. Lottie
##──────────────────────────────────────────────────────────────────────────────
-dontwarn com.airbnb.lottie.**

##──────────────────────────────────────────────────────────────────────────────
## 24. MaterialKolor
##──────────────────────────────────────────────────────────────────────────────
-dontwarn com.materialkolor.**

##──────────────────────────────────────────────────────────────────────────────
## 25. AndroidX DataStore
##──────────────────────────────────────────────────────────────────────────────
-dontwarn androidx.datastore.**

##──────────────────────────────────────────────────────────────────────────────
## 26. WorkManager — was MISSING
##──────────────────────────────────────────────────────────────────────────────
-keep class * extends androidx.work.Worker { *; }
-keep class * extends androidx.work.CoroutineWorker { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-dontwarn androidx.work.**

##──────────────────────────────────────────────────────────────────────────────
## 27. Reorderable (Compose drag-and-drop)
##──────────────────────────────────────────────────────────────────────────────
-dontwarn sh.calvin.reorderable.**

##──────────────────────────────────────────────────────────────────────────────
## 28. Palette
##──────────────────────────────────────────────────────────────────────────────
-dontwarn androidx.palette.**

##──────────────────────────────────────────────────────────────────────────────
## 29. Shimmer
##──────────────────────────────────────────────────────────────────────────────
-dontwarn com.valentinilk.shimmer.**

##──────────────────────────────────────────────────────────────────────────────
## 30. Smooth Corner Rect
##──────────────────────────────────────────────────────────────────────────────
-dontwarn com.github.racra.**

##──────────────────────────────────────────────────────────────────────────────
## 31. InnerTube module (kotlinx.serialization only; allow R8 code shrinking)
##──────────────────────────────────────────────────────────────────────────────
-keepclassmembers class com.music.innertube.models.** {
    *** Companion;
}
-keepclasseswithmembers class com.music.innertube.models.** {
    kotlinx.serialization.KSerializer serializer(...);
}
