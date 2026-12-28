# RadioKaki

A small Android player for Mediacorp's radio stations: station list, live streaming, the
standard Android media notification, artist / song title, station logos and album art. Needs Android 8 or newer.

This is an unofficial app, not affiliated with or endorsed by Mediacorp.

<p align="center">
  <img src="docs/screenshot.png" width="360" alt="Now playing screen in portrait, with album art, song progress and playback controls">
</p>

## Stations

| Language | Stations |
| --- | --- |
| English | 987FM, CLASS 95, GOLD 905, CNA938, Symphony 924, Indiego |
| Chinese | YES 933, LOVE 972, CAPITAL 958 |
| Malay | Warna 942, Ria 897 |
| Tamil | Oli 968 |

The screens follow the "Obsidian" direction: stations (filter by language or saved), now playing
with song progress, and recently played. Tap **Autoplay** at the top to have one station start when
you open the app from its icon, or set it to **Off** (the default). The moving bars are decoration;
they do not follow the audio.

Fonts are Space Grotesk and Inter, under the SIL Open Font License (`assets/fonts/`).

## Reconnect Bluetooth

The Bluetooth button on the main screen switches Bluetooth off and on, for when the car's audio
jerks, and carries on playing once the audio is back. Android only lets apps that target version 32
or lower do this, so `targetSdkVersion` stays at 32.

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
first build.

`release.keystore` is created on the first build and is not committed. Keep it, or the phone will
refuse updates.

## Install

    .toolchain/adb install --no-incremental -r build/RadioKaki.apk

Or copy the APK to the phone and open it.

## Where the data comes from

- Stream: `playerservices.streamtheworld.com/api/livestream-redirect/<mount>.aac`
- Now playing: `np.tritondigital.com/public/nowplaying?mountName=<mount>`

- Album art: the iTunes Search API (artist and title are sent to Apple).
  The station logo is shown when there is no confident match.
- Station logos are
  Mediacorp's trademarks.

Art is published as bitmaps in the media session, which Android passes to Bluetooth (AVRCP
1.6 cover art). Whether a car or speaker shows it depends on the phone and the device.

The station list is in `src/com/radiokaki/Station.java`.

## Waze

The app exposes a standard `MediaBrowserService` and media session. Third-party reports say
Waze only lists apps on its own partner list, so it may not appear there.

## License

The source code is under the [MIT License](LICENSE). The station names and logos belong to
Mediacorp, and the fonts have their own licenses; the MIT License does not cover them. The album
art in the screenshot belongs to its rights holders.
