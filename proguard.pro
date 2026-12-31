# Rules for R8, which leaves unused library code out of the APK. The classes named in the
# manifest are kept by the rules aapt2 writes. Media3's own rules only concern add-ons that are
# not used here.

# Readable names and line numbers in crash logs, for some 30 KB.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# Only used by the compiler, or by parts of Media3 that are not used here.
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**
-dontwarn androidx.exifinterface.media.ExifInterface
