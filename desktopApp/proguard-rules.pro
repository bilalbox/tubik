# Release rules for Tubik Desktop. Shrinking only; obfuscation and optimization are off in
# build.gradle.kts.

-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault

# Models parsed by kotlinx.serialization and Retrofit (same as app/proguard-rules.pro).
-keep class com.github.libretube.obj.** { *; }
-keep class com.github.libretube.api.obj.** { *; }
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class ** {
    public static ** INSTANCE;
}
-keepclassmembers class <1> {
    public static <1> INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers,allowshrinking interface * {
    @retrofit2.http.* <methods>;
}
-if interface * { @retrofit2.http.* <methods>; }
-keep interface <1>
-keep,allowshrinking interface retrofit2.Call
-keep,allowshrinking class retrofit2.Response
-keep,allowshrinking class kotlin.coroutines.Continuation

# Room instantiates the generated database by name.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class androidx.sqlite.driver.bundled.** { *; }

# protobuf-lite reads message fields reflectively (SABR).
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }

# NewPipeExtractor and the Rhino engine it uses to run YouTube's player JavaScript.
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class javax.script.** { *; }
-keep class jdk.dynalink.** { *; }

# Dispatchers.Main is loaded via ServiceLoader from kotlinx-coroutines-swing.
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory
-keep class kotlinx.coroutines.swing.SwingDispatcherFactory { *; }
-keepdirectories META-INF/services

# Coil finds its OkHttp fetcher via ServiceLoader. The service file stays in the jar, so without the
# class every image load fails. ProGuard, unlike R8, ignores the rules inside Coil's jar.
-keep class * implements coil3.util.FetcherServiceLoaderTarget { *; }
-keep class * implements coil3.util.DecoderServiceLoaderTarget { *; }

# JavaCV / JavaCPP load FFmpeg natives reflectively; keep the bridge and JNI surface.
-keep class org.bytedeco.** { *; }
-keep class org.ffmpeg.** { *; }
-keep class com.github.libretube.player.NativeMusicRemovalBridge { *; }

# JavaCV jars reference optional backends we never ship (OpenCV, JOGL/OpenCL, JavaFX,
# LibGDX, camera SDKs) and Maven plugin tooling (BuildMojo/CacheMojo inherit AbstractMojo).
# Missing superclasses also produce unresolved program-member refs (getLog, IplImage
# imageSize/imageData) that fail proguardReleaseJars unless suppressed here.
-dontwarn org.bytedeco.**
-dontwarn org.apache.maven.**
-dontwarn org.opencv.**
-dontwarn com.jogamp.**
-dontwarn javafx.**
-dontwarn com.badlogic.gdx.**
-dontwarn org.osgi.annotation.**
-dontwarn org.slf4j.**

# Optional platform hooks that never load on a desktop JVM.
-dontwarn android.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn com.google.re2j.**
-dontwarn com.oracle.svm.core.annotate.**
-dontwarn org.graalvm.nativeimage.**
-dontwarn org.mozilla.javascript.tools.**
-dontwarn org.mozilla.javascript.JavaToJSONConverters
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn java.beans.**
