#!/bin/sh
# Downloads the playback library (Media3 ExoPlayer) and what it needs into .toolchain/libs.
set -eu
cd "$(dirname "$0")"
L=.toolchain/libs
mkdir -p $L
G=https://dl.google.com/dl/android/maven2
C=https://repo1.maven.org/maven2
V=1.4.1
for a in exoplayer common datasource extractor container decoder database; do
    curl -sSfL -o $L/$a.aar $G/androidx/media3/media3-$a/$V/media3-$a-$V.aar
    python3 -I -c 'import sys,zipfile; open(sys.argv[2],"wb").write(zipfile.ZipFile(sys.argv[1]).read("classes.jar"))' $L/$a.aar $L/media3-$a.jar
    rm $L/$a.aar
done
curl -sSfL -o $L/annotation.jar $G/androidx/annotation/annotation/1.3.0/annotation-1.3.0.jar
curl -sSfL -o $L/collection.jar $G/androidx/collection/collection/1.2.0/collection-1.2.0.jar
curl -sSfL -o $L/guava.jar $C/com/google/guava/guava/33.0.0-android/guava-33.0.0-android.jar
curl -sSfL -o $L/failureaccess.jar $C/com/google/guava/failureaccess/1.0.2/failureaccess-1.0.2.jar
