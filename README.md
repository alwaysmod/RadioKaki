# RadioKaki

A small Android player for Singapore radio stations: station list, live streaming, the
standard Android media notification, artist / song title, station logos and album art. Needs Android 8 or newer.

RadioKaki works with [MediaKaki](https://github.com/alwaysmod/MediaKaki), a floating media widget
for the Screenmate One, which can show what RadioKaki is playing and control it.

This is an unofficial app, not affiliated with or endorsed by any radio station or broadcaster.

<p align="center">
  <img src="docs/home.png" width="586" alt="Main page in landscape, with the station list and 987FM playing">
  <img src="docs/screenshot.png" width="234" alt="Now playing screen in portrait, with album art, song progress and playback controls">
</p>

## Install

1. On your Android device, open the [latest release](https://github.com/alwaysmod/RadioKaki/releases/latest)
   and download `RadioKaki.apk`.
2. Open the downloaded file. If Android asks, allow your browser to install unknown apps.
3. Open RadioKaki and pick a station.

## Updates

RadioKaki asks GitHub once a day, when you open it or while a station plays, whether there is a
newer release, and tells you with a banner or a notification. You can also use
**Check for updates** at the bottom of the station list. Nothing is downloaded until you tap
**Update**, and Android asks you to confirm the install. RadioKaki reopens afterwards if you allow
it to display over other apps, and what was playing carries on. The first time, you also have to
allow RadioKaki to install apps.

## Auto-play

Choose a station under **Auto-play** and it plays when you open RadioKaki. With **Start on boot**
on, which it is unless you switch it off, the station also starts in the background when the device
starts up.

## Stations

| Language | Stations |
| --- | --- |
| English | 987FM, CLASS 95, CNA938, GOLD 905, Indiego, Kiss92, Money FM 89.3, ONE FM 91.3, Power 98, Symphony 924 |
| Chinese | 88.3Jia, 96.3 Hao FM, CAPITAL 958, LOVE 972, UFM100.3, YES 933 |
| Malay | Ria 897, Warna 942 |
| Tamil | Oli 968 |

The list is in alphabetical order, and can be filtered by language or by broadcaster (Mediacorp,
SPH Media or So Drama!).

Programme names and pictures are not shown for 88.3Jia, 96.3 Hao FM, Kiss92, Money FM 89.3,
ONE FM 91.3, Power 98 or UFM100.3.

## Album art over Bluetooth

RadioKaki gives Android the album art along with the song details, so it can show on a car or
speaker over Bluetooth. Android does the sending: this needs a device that offers AVRCP 1.6 (on
some it has to be chosen under Developer options) and a car or speaker that can display cover art.

## Reconnect Bluetooth

The Bluetooth button on the main screen switches Bluetooth off and on, and carries on playing once the audio is back.

## Build

    ./build.sh        # runs the tests, then produces build/RadioKaki.apk

No Gradle or Android Studio. You need a Java runtime (with `keytool`), Python 3, and these files
in `.toolchain/`, which is not part of the repository:

| File | From |
| --- | --- |
| `android.jar` | Android SDK platform 35 |
| `aapt2`, `zipalign`, `lib64/libc++.so` | Android SDK build-tools 35 |
| `d8.jar`, `apksigner.jar` | Android SDK build-tools 35 (in its `lib/` folder) |
| `ecj.jar` | Eclipse compiler (`org.eclipse.jdt:ecj`) from Maven Central |
| `adb` (only to install) | Android SDK platform-tools |

Playback uses Media3 ExoPlayer, which `fetch-libs.sh` downloads into `.toolchain/libs/` on the
first build. R8, which is included in `d8.jar`, leaves unused library code out of the APK; its
rules are in `proguard.pro`.

The fonts in `assets/fonts/` are cut down to Latin letters with `trim-fonts.py`, which needs
`fonttools`. You only need it to change the fonts.

`release.keystore` is created on the first build and is not committed. Keep it, or the phone will
refuse updates.

## Install your own build

    .toolchain/adb install --no-incremental -r build/RadioKaki.apk

Or copy the APK to the phone and open it.

## License

The source code is under the [MIT License](LICENSE). The station names and logos belong to
their broadcasters, and the MIT License does not cover them. Nor does it cover the fonts, which are modified
versions of Inter and Space Grotesk under the SIL Open Font License; see `assets/fonts/`. The album
art in the screenshot belongs to its rights holders.
