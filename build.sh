#!/bin/sh
# Builds build/RadioKaki.apk without Gradle, using the tools in .toolchain.
set -eu
cd "$(dirname "$0")"
T=.toolchain
[ -d $T/libs ] || ./fetch-libs.sh
LIBS=$(echo $T/libs/*.jar | tr ' ' ':')
rm -rf build/obj && mkdir -p build/obj/gen build/obj/classes build/obj/test build/obj/stubs build/obj/dex

$T/aapt2 compile --dir res -o build/obj/res.zip
$T/aapt2 link -o build/obj/unaligned.apk -I $T/android.jar --manifest AndroidManifest.xml \
    -A assets --java build/obj/gen --proguard build/obj/manifest.pro build/obj/res.zip

# android.jar lacks the class the compiler wants to see for lambdas.
java -jar $T/ecj.jar -nowarn -source 1.8 -target 1.8 -d build/obj/stubs stubs/java/lang/invoke/LambdaMetafactory.java

java -jar $T/ecj.jar -nowarn -source 1.8 -target 1.8 -encoding UTF-8 -bootclasspath $T/android.jar:build/obj/stubs -classpath $LIBS \
    \
    -d build/obj/classes $(find src build/obj/gen -name '*.java')

# Host tests
java -jar $T/ecj.jar -nowarn -source 17 -target 17 -encoding UTF-8 -d build/obj/test \
    src/com/radiokaki/Station.java src/com/radiokaki/NowPlaying.java \
    src/com/radiokaki/ArtMatch.java src/com/radiokaki/Version.java \
    src/com/radiokaki/Show.java src/com/radiokaki/Markers.java \
    src/com/radiokaki/CoverBudget.java src/com/radiokaki/ServerClock.java test/*.java
java -cp build/obj/test com.radiokaki.NowPlayingTest
java -cp build/obj/test com.radiokaki.VersionTest
java -cp build/obj/test com.radiokaki.ShowTest
java -cp build/obj/test com.radiokaki.MarkersTest
java -cp build/obj/test com.radiokaki.CoverBudgetTest
java -cp build/obj/test com.radiokaki.ServerClockTest
java -cp build/obj/test com.radiokaki.StationTest

# R8, which is in d8.jar too, leaves out the library code that is not used.
java -cp $T/d8.jar com.android.tools.r8.R8 --release --min-api 26 --lib $T/android.jar \
    --pg-conf proguard.pro --pg-conf build/obj/manifest.pro \
    --pg-map-output build/mapping.txt \
    --output build/obj/dex $(find build/obj/classes -name '*.class') $T/libs/*.jar
(cd build/obj && python3 -c 'import zipfile; zipfile.ZipFile("unaligned.apk","a",zipfile.ZIP_DEFLATED).write("dex/classes.dex","classes.dex")')
$T/zipalign -f 4 build/obj/unaligned.apk build/obj/aligned.apk

# A personal signing key, created once. Keep it: updates must be signed with the same key.
[ -f release.keystore ] || keytool -genkeypair -keystore release.keystore -storepass radiokaki \
    -keypass radiokaki -alias radiokaki -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=RadioKaki"
java -jar $T/apksigner.jar sign --ks release.keystore --ks-pass pass:radiokaki \
    --v1-signing-enabled false \
    --out build/RadioKaki.apk build/obj/aligned.apk
java -jar $T/apksigner.jar verify build/RadioKaki.apk
ls -l build/RadioKaki.apk
