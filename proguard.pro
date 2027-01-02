# Rules for R8, which leaves unused library code out of the APK. The classes named in the
# manifest are kept by the rules aapt2 writes. Media3's own rules only concern add-ons that are
# not used here.

# Short names. build/mapping.txt turns those in a crash log back into the real ones: keep the one
# of each release.
-repackageclasses
-allowaccessmodification
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Only used by the compiler, or by parts of Media3 that are not used here.
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**
-dontwarn androidx.exifinterface.media.ExifInterface
