<!--
SPDX-License-Identifier: AGPL-3.0-only
SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
-->
# Publit ohne Google Play: GitHub Releases, Obtainium, F-Droid

Publit für Android gibt es in zwei Varianten. `play` (Google Play) nutzt Google-Dienste, `foss` nutzt keine
einzige Google-Bibliothek: Standort über das System, Tickets lesen mit Tesseract und ZXing, kein Papier-Scanner,
keine Uhr-Verbindung, Unterstützen über publit.eu. Die `foss`-Variante erscheint als signiertes GitHub Release in
diesem Repository (Publit#118).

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
   - `PUBLIT_UPLOAD_ALIAS` (optional, Standard `publit-upload`)
2. `versionName` in `android-native/app/build.gradle.kts` ist die Version. Das Tag muss dazu passen:
   `git tag -a android-v0.15.0 -m "Publit 0.15.0" && git push origin android-v0.15.0`
3. Der Workflow baut, prüft (keine Google-Bibliotheken in den Abhängigkeiten und in der APK, signiert mit dem
   Upload-Schlüssel statt dem öffentlichen Testschlüssel) und veröffentlicht `publit-foss-X.Y.Z.apk`,
   `publit-32bit-foss-X.Y.Z.apk` und je eine `.sha256`-Datei. Die Release Notes kommen aus den `notes` des neuesten
   Eintrags in `android-native/app/src/main/assets/ReleaseNotes.json`, sonst aus der Tag-Nachricht.
   Ein manueller Start ohne Tag baut und prüft nur und legt die APKs als Workflow-Artefakt ab.

Eine Version wird nie wiederverwendet: Gibt es das Release schon, bricht der Workflow ab. Der `versionCode` ist die
letzte Laufnummer des Workflows `android-native.yml` und steigt damit immer.

Der Upload-Schlüssel ist jetzt auch die Identität dieses Kanals. Wird er in der Play Console einmal zurückgesetzt,
muss der alte Keystore für die GitHub Releases erhalten bleiben, sonst können Obtainium-Nutzer nicht mehr updaten.

## Was für F-Droid noch fehlt

- **Metadaten:** liegen schon im fastlane-Format in `fastlane/metadata/android/en-US` und `de-DE` (`title.txt`,
  `short_description.txt`, `full_description.txt`, Icon, Feature-Grafik, Screenshots). Offen: Die Beschreibung nennt
  Wear OS, das die `foss`-Variante nicht hat; Changelogs müssen als `changelogs/<versionCode>.txt` zum jeweiligen
  `versionCode` passen (bisher nur `59.txt`).
- **Fester versionCode im Quellcode:** F-Droid baut aus dem Tag und kennt keine CI-Laufnummer. Entweder
  `versionCode` pro Release in `build.gradle.kts` eintragen oder im F-Droid-Rezept `PUBLIT_VERSION_CODE` setzen.
- **Strings ohne Download:** Der Build holt `Localizable.xcstrings` aus dem iOS-Repository
  (`scripts/fetch-ios-strings.sh`). F-Droid baut offline: Strings einchecken oder das iOS-Repository als `srclib`
  eintragen.
- **Reproduzierbarer Build:** Damit F-Droid unsere signierte APK ausliefert (dieselbe Signatur wie hier, Nutzer können
  zwischen GitHub und F-Droid wechseln), muss der eigene Build Byte für Byte gleich sein: gleiche JDK-, Gradle-,
  AGP- und Build-Tools-Versionen, fester `versionCode`, keine Zeitstempel oder Pfade in der APK, deterministisches R8
  und Baseline Profile. Zum Prüfen zweimal sauber bauen und mit `apksigcopier compare` vergleichen. Ohne
  reproduzierbaren Build signiert F-Droid mit eigenem Schlüssel; dann ist ein Wechsel nur per Neuinstallation möglich.
- **Rezept in fdroiddata:** Merge Request mit `metadata/io.github.elija7580.publit.yml` (Flavor `foss`,
  `subdir: android-native/app`, `gradle: [foss]`, Tag-Muster `android-v*`, `AutoUpdateMode: Version`,
  `UpdateCheckMode: Tags ^android-v.*$`). `tesseract4android` kommt bisher von JitPack
  (`android-native/settings.gradle.kts`); F-Droid nimmt fertige Binärdateien von dort nicht an, die Bibliothek muss
  aus dem Quellcode gebaut werden (`srclib`) oder aus Maven Central kommen. Die Tesseract-Modelle in
  `app/src/foss/assets/tessdata` brauchen eine Lizenzangabe (Apache-2.0).
- **Anti-Features prüfen:** keine Werbung und kein Tracking. Netzdienste (Transitous, OpenFreeMap, Overpass) sind
  frei; der optionale Wallet-Signierdienst bleibt im F-Droid-Build leer.
