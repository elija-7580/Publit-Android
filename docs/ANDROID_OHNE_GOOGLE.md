<!--
SPDX-License-Identifier: AGPL-3.0-only
SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
-->
# Publit ohne Google Play: GitHub Releases, Obtainium, F-Droid

Publit für Android ist eine einzige Variante ohne Google-Bibliothek (Publit#226): Standort über das System,
Tickets lesen mit Tesseract und ZXing, kein Papier-Scanner, die laufende Fahrt auf der
Wear-OS-Uhr direkt über Bluetooth LE (Publit#242), Unterstützen über publit.eu.
Dieselbe App geht zu Google Play und erscheint als signiertes GitHub Release in diesem Repository (Publit#118).

## Installieren mit Obtainium

[Obtainium](https://github.com/ImranR98/Obtainium) holt Updates direkt aus den GitHub Releases.

1. Obtainium installieren und öffnen, **App hinzufügen**.
2. Als Quelle die Repository-URL eintragen: `https://github.com/elija-7580/Publit-Android`
3. Unter den Einstellungen der Quelle als **Filter für APK-Dateinamen** (Regulärer Ausdruck) eintragen:
   `publit-foss-.*\.apk`
   Ältere 32-Bit-Handys nehmen stattdessen `publit-32bit-foss-.*\.apk`.
4. **Hinzufügen**, dann **Installieren**. Obtainium meldet künftig neue Versionen von selbst.

Wichtig: Die Releases tragen eine andere Signatur als die Google-Play-App und als die Testbuilds unter
`native-latest`. Ein Update von dort klappt nicht, die alte App muss einmal deinstalliert werden (gespeicherte Fahrten
und Tickets vorher sichern).

Ohne Obtainium: Die APK unter *Releases* laden und installieren. Zum Prüfen liegt neben jeder APK eine
`.sha256`-Datei (`sha256sum -c publit-foss-X.Y.Z.apk.sha256`); der SHA-256 des Signaturzertifikats steht in den
Release Notes.

## Ein Release veröffentlichen

Das macht der Workflow `.github/workflows/android-foss-release.yml`.

1. Einmalig drei Repository-Secrets anlegen (*Settings → Secrets and variables → Actions*). Ohne sie bricht der
   Workflow mit einer Meldung ab, die die fehlenden Namen nennt:
   - `PUBLIT_UPLOAD_KEYSTORE_BASE64`: der Upload-Keystore der Play-Version als Base64 (`base64 -i upload.jks | pbcopy`)
   - `PUBLIT_UPLOAD_PASSWORD`: Passwort von Keystore und Schlüssel
   - `PUBLIT_UPLOAD_ALIAS`: der Alias des Schlüssels, `upload` (optional, das ist auch der Standard)
2. `versionName` in `android-native/app/build.gradle.kts` ist die Version. Das Tag muss dazu passen:
   `git tag -a android-v0.15.0 -m "Publit 0.15.0" && git push origin android-v0.15.0`
3. Der Workflow baut, prüft (keine Google-Bibliotheken in den Abhängigkeiten und in der APK, signiert mit dem
   Upload-Schlüssel statt dem öffentlichen Testschlüssel) und veröffentlicht `publit-foss-X.Y.Z.apk`,
   `publit-32bit-foss-X.Y.Z.apk` und je eine `.sha256`-Datei. Die Release Notes kommen aus den `notes` des neuesten
   Eintrags in `android-native/app/src/main/assets/ReleaseNotes.json`, sonst aus der Tag-Nachricht.
   Ein manueller Start ohne Tag baut und prüft nur und legt die APKs als Workflow-Artefakt ab.

Eine Version wird nie wiederverwendet: Gibt es das Release schon, bricht der Workflow ab. Der `versionCode` ist das
feste `releaseVersionCode` in `android-native/app/build.gradle.kts` (Major·1.000.000 + Minor·1.000 + Patch, für
0.15.0 also 15000). Es wird zusammen mit `versionName` erhöht, der Build bricht ab, wenn beide nicht passen, und der
Workflow lehnt einen `versionCode` ab, der nicht über dem letzten Release liegt. Google Play bekommt dieselbe Zahl:
`-Ppublit.bundle=true -Ppublit.release=true :app:bundleRelease`.

Der Upload-Schlüssel ist jetzt auch die Identität dieses Kanals. Wird er in der Play Console einmal zurückgesetzt,
muss der alte Keystore für die GitHub Releases erhalten bleiben, sonst können Obtainium-Nutzer nicht mehr updaten.

## Was für F-Droid noch fehlt

Ein Entwurf des Rezepts liegt in [`fdroid/io.github.elija7580.publit.yml`](../fdroid/io.github.elija7580.publit.yml).
Einreichen kann nur Elijá: `https://gitlab.com/fdroid/fdroiddata` forken, die Datei als
`metadata/io.github.elija7580.publit.yml` hinzufügen, `fdroid lint` und `fdroid build -v -l io.github.elija7580.publit`
laufen lassen und einen Merge Request öffnen.

Erledigt: eine einzige Variante ohne Google-Bibliothek, fester `versionCode` im Quellcode (`releaseVersionCode`),
unsignierter Build (`-Ppublit.unsigned=true`), Lizenz `AGPL-3.0-only` mit `LICENSE` im Repository, fastlane-Metadaten
in `fastlane/metadata/android/en-US` und `de-DE` (Titel, Kurz- und Langbeschreibung, Icon, Bilder).

Offen:
- **Tesseract4Android aus dem Quellcode:** Die Bibliothek kommt bisher als fertige Datei von JitPack
  (`android-native/settings.gradle.kts`). F-Droid nimmt das nicht an. Das Rezept baut sie deshalb als `srclib` selbst
  (`publishToMavenLocal`) und ersetzt JitPack durch `mavenLocal()`; dafür braucht fdroiddata einen Eintrag
  `srclibs/Tesseract4Android.yml`, und der Gradle-Task muss geprüft werden. Die Texterkennung bleibt so erhalten.
- **Strings ohne Download:** Der Build holt `Localizable.xcstrings` aus dem iOS-Repository. Das Rezept nimmt es als
  `srclib` `PublitIOS` (Eintrag `srclibs/PublitIOS.yml` anlegen), auf dem Stand von `upstream/IOS_COMMIT`.
- **Wear-OS-App:** nutzt Play Services; das Rezept entfernt `android-native/wear` vor dem Build.
- **Reproduzierbarer Build:** Damit F-Droid die hier signierte APK ausliefert (dieselbe Signatur wie die GitHub
  Releases, Wechsel ohne Neuinstallation), muss der F-Droid-Build Byte für Byte gleich sein: gleiche JDK-, Gradle-,
  AGP- und Build-Tools-Versionen, keine Zeitstempel oder Pfade in der APK, deterministisches R8 und Baseline Profile.
  Prüfen: zweimal sauber bauen und mit `apksigcopier compare` vergleichen; dann im Rezept `Binaries:` und
  `AllowedAPKSigningKeys:` setzen. Ohne das signiert F-Droid mit eigenem Schlüssel.
- **Changelogs:** `fastlane/metadata/android/<sprache>/changelogs/<versionCode>.txt` pro Release (vorhanden: `59.txt`, `15000.txt` für 0.15.0, `1002000.txt` für 1.2.0).
- **Anti-Features prüfen:** keine Werbung, kein Tracking, keine Google-Bibliothek. Netzdienste (Transitous,
  OpenFreeMap, Overpass) sind frei. `androidx.health.connect` (Geh- und Radtempo, nur nach Zustimmung) spricht unter
  Android 14 mit der Health-Connect-App aus dem Play Store; F-Droid könnte das als `NonFreeDep` werten. Der optionale
  Wallet-Signierdienst bleibt im F-Droid-Build leer.
