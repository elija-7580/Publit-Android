# Publit for Android

> **Moved.** Since 6 December 2026 the Android app lives in [elija-7580/Publit](https://github.com/elija-7580/Publit) under [`android/`](https://github.com/elija-7580/Publit/tree/main/android), with its history. This repository is archived; old releases (up to `android-v1.2.0`) and issues stay here. New releases, issues and pull requests: [elija-7580/Publit](https://github.com/elija-7580/Publit).

**One app for local and long-distance public transport across Europe.** The Android version of
[Publit](https://github.com/elija-7580/Publit): free, open source, no ads, no tracking.
Website: [publit.eu](https://publit.eu) · Downloads: [Google Play test](https://play.google.com/apps/testing/io.github.elija7580.publit),
[GitHub Releases](https://github.com/elija-7580/Publit-Android/releases) (also for Obtainium).

![Android 8+](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-black)
![target 36](https://img.shields.io/badge/targetSdk-36-black)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF)
[![License: AGPL-3.0-only](https://img.shields.io/badge/license-AGPL--3.0--only-blue)](LICENSE)

## What this is

A native Kotlin + Jetpack Compose app, ported feature by feature from the iOS app (Swift is the reference,
same screens, same design, same 15 languages). The active branch is `native-android`; the code lives in
[`android-native/`](android-native):

| Folder | What |
| --- | --- |
| `android-native/app/` | Phone app: `core/` (strings, formatting, geo), `data/` (models, Transitous/MOTIS client, routing logic, live sources, account), `ui/` (screens), `tickets/`, `watch/`, widgets |
| `android-native/wear/` | Wear OS app (nearby departures, live trip and map from the phone over Bluetooth LE) |
| `android-native/tools/` | Build helpers (strings from the iOS catalog, release notes, FOSS check) |
| `services/google-wallet-signer/` | Optional signing service for Google Wallet export |
| `fastlane/metadata/android/` | Store texts and screenshots |
| `fdroid/` | F-Droid build recipe |
| `upstream/`, `Sources/` | Reference material from the iOS repo (string catalog and docs used by the build) |

Porting status and architecture rules: [android-native/PORTING.md](android-native/PORTING.md).

## One build without Google services

The phone app is a single build without any Google library: platform location, Tesseract and ZXing for tickets,
support only via publit.eu (no Play Billing), the trip under way goes to the watch over Bluetooth LE.
CI fails if a Google service library or class gets in (`android-native/tools/check-foss-apk.sh`).
The same build goes to Google Play, GitHub Releases and F-Droid. The Wear OS app still uses Google Play services.
Details (German): [docs/ANDROID_OHNE_GOOGLE.md](docs/ANDROID_OHNE_GOOGLE.md).

## Building

CI builds and tests every pull request against `native-android` (`.github/workflows/android-native.yml`).
Locally (JDK 21, Android SDK):

```sh
scripts/fetch-ios-strings.sh                 # string catalog from the iOS repo
cd android-native && gradle :app:assembleDebug :app:testDebugUnitTest
```

Release builds take the upload key from the environment (`PUBLIT_UPLOAD_KEYSTORE`, `PUBLIT_UPLOAD_PASSWORD`);
a tag `android-vX.Y.Z` publishes the signed APK through `.github/workflows/android-foss-release.yml`.
`android-native/app/publit-test.jks` (password `publit-test`) is a deliberately public **test key** for CI builds
only; it signs nothing that is distributed. Store release steps: [docs/PLAY_RELEASE.md](docs/PLAY_RELEASE.md).

## Data and privacy

Routing and departures from [Transitous](https://transitous.org) (MOTIS API) plus operators' public live feeds,
map tiles from [OpenFreeMap](https://openfreemap.org), nearby places from the [Overpass API](https://overpass-api.de)
(OpenStreetMap). Map data © OpenStreetMap contributors. No tracking; the optional Publit account is only used for
tickets. Privacy policy: [publit.eu/privacy](https://publit.eu/privacy).

## License

Publit for Android is licensed under the GNU Affero General Public License, version 3 only
(`AGPL-3.0-only`, [LICENSE](LICENSE), [LICENSING.md](LICENSING.md)). The name and logo are not licensed
([TRADEMARKS.md](TRADEMARKS.md)). Parts derived from the upstream iOS app in [`upstream/`](upstream) keep their
notice ([upstream/LICENSE](upstream/LICENSE)).
