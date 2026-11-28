# Retrofit service interfaces (generic return types are read reflectively)
-keep,allowobfuscation,allowshrinking interface com.scrobblestats.app.data.remote.LastFmApi
-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Open source app: obfuscation brings no benefit, and renaming is a source of
# non-deterministic output. Keep shrinking/optimization, skip renaming -> reproducible builds.
-dontobfuscate
