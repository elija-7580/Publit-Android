# Publit native Android — porting plan and status

Goal: Publit for Android as a native Kotlin + Jetpack Compose app, as light and fast as possible.
The iOS app (Swift, `Sources/Publit/`) is the reference; Android is ported feature by feature, not shared.
The old Skip Gradle project (`Android/`) is removed; `Sources/` stays as the read-only iOS reference until porting is finished.

## Rules (every session)
- Read only this file, `CLAUDE.md` and the iOS files of the current milestone. No repo-wide exploration.
- Port behaviour 1:1 from Swift; keep English string keys exactly as in Swift (`L10n.t("Nearby")`, `L10n.f("%lld min", n)`).
- Architecture: `data/` (models, API, pure logic, unit-tested) → `ui/<screen>/` ViewModel (StateFlow) + Composables.
  Location/GPS only while a screen is resumed. No new libraries without need.
- Build on GitHub Actions (local Maven downloads get rate-limited). Read only the error lines of the log.
- Commit + push after every finished step (session limits end work without warning); WIP is pushed and marked in the status.
- Each milestone ends with: tests green, APK on release `native-latest`, status below updated, commit + push.
- Device: Huawei Mate 20 Lite (Android ≤10, slow). Test there; crash report is shown in-app at next start.

## Layout
`app/src/main/java/io/github/elija7580/publit/`: `core/` (L10n, Fmt, Geo), `data/` (TransitModels, ModeStyle,
LineColors, Alerts, StopGrouping, TransitousClient), `location/LocationRepository`, `ui/` (Theme, Components,
NearbyViewModel, PublitApp, StopScreen, PlanScreen, TripScreen, PublitMap, StationMapScreen, SavedScreen, SettingsScreen), `CrashLog`, `PublitApplication`, `MainActivity`.
Strings: `tools/strings.py` turns the iOS catalog into `assets/strings/<lang>.json` (CI step, not committed).
Two test APKs per release: arm64 (`Publit-native.apk`) and 32-bit ARM (`Publit-native-32bit.apk`). App ID `io.github.elija7580.publit` (replaces the old Skip build; uninstall that once, its signing key differs), fixed test key `app/publit-test.jks` until the Play upload key is a CI secret.

Eine Variante ohne Google-Dienste (Publit#226, vorher Flavors `play` und `foss`): Standort über GPS/Netz des Systems (`location/FusedLocation.kt` ist nur noch der leere Rückfall), ZXing liest Codes, Tesseract liest Text mit den tessdata_fast-Modellen deu/eng/fra/ita/spa in `app/src/main/assets/tessdata`, kein Papier-Scanner (`TicketVision.canScanPaper = false`), Unterstützen nur über publit.eu (`SupportBilling.webOnly`, kein Bezahlknopf, kein Play Billing), die laufende Fahrt geht direkt über Bluetooth LE zur Wear-OS-Uhr (`watch/WatchLink`, Publit#242, siehe unten). Dieselbe APK/AAB geht zu Google Play, GitHub Releases und F-Droid. `android-native.yml` bricht ab, sobald eine Google-Bibliothek (Play Services, Firebase, ML Kit, Play Core, Play Billing) in `releaseRuntimeClasspath` oder eine Google-Klasse in der APK landet (`tools/check-foss-apk.sh`). Die Wear-OS-App (`wear/`) nutzt weiter Play Services (Standort; Data Layer nur noch für ältere Handy-Builds). `.github/workflows/android-device-test.yml` testet die eine Variante im Emulator: Gerätetests in `app/src/androidTest` (Tickettext, QR und binäre Aztec-Codes aus Bild und PDF), die vier Demodaten-Ansichten (`screenshots/capture.py`) und 2500 Zufallseingaben ohne Absturz. Signierte Releases für Obtainium (Publit#118): Tag `android-vX.Y.Z` startet `.github/workflows/android-foss-release.yml` (Secrets `PUBLIT_UPLOAD_KEYSTORE_BASE64`, `PUBLIT_UPLOAD_PASSWORD`, optional `PUBLIT_UPLOAD_ALIAS`, Standard `upload`). Release-`versionCode` ist das feste `releaseVersionCode` in `app/build.gradle.kts` (Major·1.000.000 + Minor·1.000 + Patch, mit `versionName` erhöhen); CI-Testbuilds zählen weiter die Laufnummer. F-Droid-Entwurf: `fdroid/io.github.elija7580.publit.yml`, offene Punkte in `docs/ANDROID_OHNE_GOOGLE.md`.

## Milestones
| # | Milestone | iOS sources | Status |
|---|-----------|-------------|--------|
| 1 | Scaffold, core logic, location, Nearby | NearbyView, TransitModels, StopGrouping, TransitFilter, LineColors, ModeStyle | done (Google + GPS + network location, crash report in-app) |
| 2 | CI build + release `native-latest`, compile fixes, unit tests | – | done (`.github/workflows/android-native.yml`, 1.8 MB APK) |
| 3 | Stop departures + lines view, bottom tabs, navigation | NearbyView (StopDeparturesView), LineGrouping | done |
| 4 | Place search + Plan (route search, results) | PlanView, PlaceSearchView, PlanModel, TransitousClient.plan, Reach | done (route options, fares, smart routing: ranking, badges, change chances, backups, learning, own walking speed from Health Connect; street comparison) |
| 5 | Itinerary detail + trip view | ItineraryDetailView, TripView, TripStatus | done (trip view: stops, live progress, route here/from here; map follows in 6, save line in 7) |
| 6 | Map (MapLibre) + station map | Views/Map, StationMapView, MapLayers | done (MapLibre/OpenFreeMap: trip + route map, station map with search, mode filter, live line shapes and moving vehicles, sharing stations and vehicles, layers, satellite (Sentinel-2), category search (OpenStreetMap places via Overpass)) |
| 7 | Saved places/lines/trips, settings, onboarding | FavoritesView, FavoritesStore, SettingsView, OnboardingView | done (Home/Work, saved stops/places/lines, save stop + save line, line departures, settings: start screen/data/about, onboarding; settings for map/route options/notifications/diagnostics as their features arrive) |
| 8 | Live trip, notifications, reminders | LiveTripView, Notifications/* | done (saved + past trips, trip actions, leave/get-off reminders, live notification, restored after reboot; live guide: stages, cues with vibration and spoken directions, missed/off-route/risky change with alternatives and switch; saved-line alerts every ~30 min) |
| 9 | Live sources overlay, offline cache | LiveSources*, ResponseCache | done (offline copies + note; all extra live sources: ÖBB, Wiener Linien, search.ch, VRR, VBB, RMV, VBN, NAH.SH, VRN, ACTV, SL, Carris Metropolitana, TfL; settings toggle and source list) |
| 10 | Tickets, widget, Wear OS | Tickets/*, DroidWidget.kt, Android/wear | done: tickets as passes (on-device recognition with ML Kit + the full TicketTextParser, ZXing redraw, wallet, detail at full brightness, editor with field assignment, archive, trip tickets), widget (Glance), Wear OS (module `wear/`; the trip under way from the phone over Bluetooth LE (`watch/WatchLink` → `wear/PhoneLinkService`, Publit#242; before Publit#226 via the Data Layer item `/live-trip`): live screen `LiveTripActivity` with labelled countdown, vehicle, progress and stages, map `LiveMapActivity` (MapLibre, OpenFreeMap dark, legs in line colours, walks dotted, stops, own position; opens on the leg under way), an ongoing activity on the watch face, opens by itself when a trip starts and once each time the app comes to the front), operator logos (Wikidata/Wikimedia Commons, website icon fallback), Google Wallet export via services/google-wallet-signer (hidden until the repo variable WALLET_SIGNER_URL is set) |
| 11 | Switch app ID to `io.github.elija7580.publit`, release signing, remove Skip port | – | app ID switched, Skip Gradle project and its workflow removed; open: Play upload key as CI secret (owner), then remove `Sources/` |

## Live-Fahrt auf einen Blick (2026-11-29, iOS `LiveGlance`/`LiveFreshnessLine`/`LiveTripRefresher`, Publit#258)
- [x] `data/LiveGlance.kt`: Gleis, das jetzt zählt (`platform`: beim Gehen und Warten das Abfahrtsgleis der nächsten Fahrt, während der Fahrt das Ankunftsgleis, `changed` bei Gleiswechsel) und wie frisch die Zeiten sind (`freshness`: Live / Fahrplan / nicht aktuell ab 150 s / keine Verbindung, wenn ein Laden scheiterte und die Zeiten älter als 60 s sind).
- `ui/LiveTrip.kt`: Zeile `FreshnessLine` über der Etappenkarte (grün „Live · updated …“, grau „Timetable times · no live data“, orange mit Warnsymbol „Not current · as of …“/„No connection · as of …“, Tipp lädt neu, Kreisel beim Laden); Etappenkarte zeigt neben den Zeiten „Platform x“ (fett, orange bei Gleiswechsel); die Knopfzeile „Back to now“/„Trip overview“ im Panel entfällt (Kartentaste und erste Karte bleiben). Peek-Höhe +30 dp.
- `ui/SavedTripScreen.kt`: die gestartete Fahrt lädt alle 30 s statt 60 s (übersprungen, wenn die Live-Leiste sie in den letzten 25 s geladen hat), merkt sich den letzten Fehlschlag (`failedAt`) und gibt Laden/Neu-laden an `LiveTripScreen`.
- Texte vorerst in `tools/strings-android.json`, bis `upstream/IOS_COMMIT` den iOS-Katalog mit diesen Schlüsseln holt. Test `LiveGlanceTest`. `versionName` unverändert. Nicht am Gerät getestet.

## Ortssuche: Haltestellen mit „…str.“ und der eigene Ort zuerst (2026-11-29, iOS #112/#227 `SearchBias`, Publit#255)
- [x] `data/SearchBias.kt`, angewendet in `PlanViewModel.query`: Die Suche zeigte die Treffer genau so, wie der Router sie liefert. „Torstr“ in Berlin mischte die Berliner Torstraße mit Haltestellen in Ulm, Lübeck und Merzig; „Friedrichstraße“ fand keine einzige Berliner Haltestelle, weil die Fahrpläne dort „Friedrichstr.“ schreiben. Jetzt: Treffer, die mehr als 40 km vom Suchanker entfernt liegen (`FAR_DISTANCE`, `isFar`), stehen hinter allen Treffern in der Nähe; innerhalb beider Gruppen bleibt die Reihenfolge des Routers (`nearFirst`). Der Anker ist der Standort, sonst Zuhause, Arbeit oder der erste gespeicherte Ort (`anchor`, `FavoritesStore.State.anchors`), und er geht auch als `place` an den Router; so bevorzugt die Suche ohne Standortfreigabe trotzdem den eigenen Ort. Endet ein Wort der Eingabe auf „straße“/„strasse“, fragt die App gleichzeitig dieselbe Eingabe mit „str.“ nur nach Haltestellen (`abbreviated`, `TransitousClient.geocode(type = "STOP")`, derselbe Parameter `type` wie auf iOS) und hängt die neuen Treffer an (`adding`). Scheitert diese zweite Anfrage, bleibt die Suche wie bisher; die 300 ms Wartezeit beim Tippen bleiben.
- Gleicher Ort in beiden Antworten: iOS vergleicht `GeocodeMatch.id`. Adressen kommen vom Router mit leerer ID (im Mitschnitt „Torstr“ drei Stück), und eine ID kann für zwei Adressen stehen (siehe „Gespeicherte Adressen mit gleicher ID“). `adding` vergleicht deshalb Art, ID, Name und Koordinate (auf etwa 1 m).
- `PlanViewModel` bekommt die gespeicherten Orte als Funktion im Konstruktor (`savedPlaces`, Standard: keine); `MainActivity` übergibt sie für Planen und „Where to now?“ aus `app.favorites`.
- Nicht übernommen (gibt es auf Android nicht): die Rangfolge `PlaceSearchRanking` mit Apples Vorschlägen, `SearchBias.words` („Straße“ = „Str.“ beim Wortvergleich), die Suchbereiche (Haltestellen/Adressen/Orte) und die weitere Suche ohne Anker (`needsWiderSearch`). Die Suche der Stationskarte, des Widgets und der Kalendertermine bleibt unverändert.
- Tests: `PlaceSearchBiasTest` mit drei echten Router-Antworten für Berlin vom 29.11.2026 (`geocode_berlin_torstr.json`, `geocode_berlin_friedrichstrasse.json`, `geocode_berlin_friedrichstr_stops.json`, dieselben Dateien wie auf iOS). Kein neuer Text, kein „What's new“-Eintrag, `versionName` unverändert. Nicht am Gerät getestet.

## Kaputte Streckenverläufe auf der Live-Karte (2026-11-29, iOS `LiveMap.trackPoints`/`LiveMap.shapeKey`, Publit#224)
- [x] `data/LiveMap.kt`: Ein Abschnitt, dessen Streckenverlauf mehr als 2,5-mal so lang ist wie die Luftlinie zwischen seinen zwei Halten (und mindestens 1 km länger), folgt nicht den Gleisen. Er wird als gerade Linie von Halt zu Halt gezeichnet, das Fahrzeug fährt auf ihr (`trackPoints`). Metrovalencia lieferte für 500 m zwischen zwei Stationen Zickzacks von 10 bis 24 km quer durch die Stadt (Reddit-Meldung, Valencia); in Paris und München gibt es einzelne solche Stücke. Gerade Stücke werden je Linienfarbe nur einmal gezeichnet, egal in welche Richtung (`shapeKey`).
- Nicht übernommen (gab es auf Android noch nicht): die iOS-Regel gegen den geraden Sprung zur Endhaltestelle (`isTerminusJump`) und der Stop-zu-Stop-200-km-Filter; Android filtert weiter nach `distance` > 200 km.
- Tests: `ShapelessLinesTest` mit einer echten `/map/trips`-Antwort aus Valencia (Metro und Tram, 29.11.2026, `map_trips_valencia.json`, dieselbe Datei wie auf iOS). Kein neuer Text. Nicht am Gerät getestet.

## „What's new“ aus der gemeinsamen Release-Notes-Datei (2026-11-29, Publit#139, Android-Teil)
- [x] `assets/ReleaseNotes.json` (dieselbe Datei wie auf iOS, neueste zuerst, Titel und Satz in 15 Sprachen), `data/ReleaseNotes.kt`, `ui/WhatsNewSheet.kt`: Nach einem Update zeigt ein Bottom Sheet „What's new in Publit“ die Punkte aller neueren Einträge (neueste zuerst, höchstens 4) mit Symbol, Titel und einem Satz in der Gerätesprache (sonst Englisch), darunter die Community-Karte und „Continue“. Einstellungen → About → „What's new in Publit“ zeigt die neuesten 4 Punkte jederzeit. Die eingebauten Android-Notizen (`WhatsNew` in `data/Community.kt`) sind entfernt; neue Notizen kommen nur noch über die Datei.
- Zählung: Die Datei zählt nach iOS-Builds, der Android-versionCode ist die CI-Laufnummer und passt nicht dazu. Darum gilt der neueste `build` der mitgelieferten Datei als Stand dieser Android-Version. Gespeichert werden `whatsNewBuild` (zuletzt gesehener iOS-Build) und `whatsNewVersionCode`; geprüft wird nur, wenn der versionCode gestiegen ist. Eine Neuinstallation (Onboarding) speichert nur den Stand. Der alte Zähler `whatsNewRelease` (1–10) zählt als gesehen bis zum passenden iOS-Build (10 → 110), so wiederholt das erste Update nichts.
- Punkte nur für Apple-Geräte fallen weg (Symbol `ipad…`, `…iphone`, `applewatch`, `capsule.portrait` oder „iPad“, „iPhone“, „Dynamic Island“, „Apple Watch“ im englischen Text). Optional kann ein Punkt `"platforms": ["ios"]` bzw. `["ios","android"]` tragen; dann gilt nur das. SF-Symbol-Namen werden auf Material-Icons abgebildet (auch verkürzt: `bell.badge` → `bell`), sonst Glühbirne.
- Offen: Die Datei beschreibt iOS-Builds; Punkte, die Android noch nicht hat (z. B. Build 114 „Clearer route list“, „Fewer look-alike routes“, falls nicht portiert), erscheinen trotzdem, solange sie nicht mit `platforms` markiert sind. Uhr-Kurzliste (Wear OS) nicht Teil dieser Änderung.
- Tests: `ReleaseNotesTest` (Datei liest sich, jeder Punkt hat alle Sprachen der Datei, jedes gezeigte Symbol hat ein Icon, Auswahl: gesehen/aktuell/Grenze/Neuinstallation/gleicher versionCode/alter Zähler, Apple-Punkte, Sprache mit Rückfall). Kein neuer Text (Schlüssel „What's new in Publit“, „Continue“ aus dem iOS-Katalog), `versionName` unverändert. Nicht am Gerät getestet.

## Gesamtfrist für Anfragen (2026-11-29, iOS Build 112 Stabilitätsprüfung, Publit#218)
- [x] `data/HttpDeadline.kt` `HttpDeadline.within`: Bisher galten nur Verbindungs- und Schweigefrist; eine Antwort, die Byte für Byte eintröpfelt, setzte die Schweigefrist mit jedem Byte zurück und endete nie. Jetzt schließt ein Wächter die Verbindung nach der Gesamtfrist, gleich wie langsam die Bytes kommen: Router (Transitous/MOTIS, alle Anfragen über `TransitousClient.get`) nach 90 s, Live-Quellen der Betreiber (`LiveHTTP.text`) nach 20 s, wie auf iOS. Die Frist wirft `DeadlineExceededException` (eine `SocketTimeoutException`), also gilt sie wie jeder Verbindungsabbruch: Router-Anfragen zeigen die Offline-Kopie mit Hinweis oder den üblichen Fehler. Anfragen, die rechtzeitig fertig sind, bleiben unverändert.
- Tests: `RequestDeadlineTest` gegen einen lokalen `ServerSocket`, der seine Antwort Byte für Byte schickt (Router ohne und mit Offline-Kopie, Live-Quelle, rechtzeitige Antwort). Kein neuer Text, keine neue Berechtigung, kein neues Netzwerkziel. Nicht am Gerät getestet.

## „Arrive by“: keine Route in falscher Richtung (2026-11-26, iOS `Itinerary.runsBackwards`, Publit#188)
- [x] `data/PlanModels.kt` `Itinerary.runsBackwards(from, to)`, `PlanResponse.facing(from, to)`, angewendet in `TransitousClient.plan`: Mit Smart Routing schickt die App `slowDirect=true`; zusammen mit `arriveBy=true` liefert der Server zusätzlich Direktfahrten, die am Ziel beginnen und am Start enden (Bus in Gegenrichtung, Fußwege mit Längen der verkehrten Route). Eine Route, deren Anfang näher am Ziel liegt als am Start und deren Ende näher am Start als am Ziel, wird verworfen, bevor sie in Planen, beim Nachladen, bei „Go on another way“ oder „Faster“ ankommt. Liegen Start und Ziel weniger als 200 m auseinander, wird nichts aussortiert. `slowDirect` wird weiter mitgeschickt: Rechnet der Server es richtig, erscheinen die Direktfahrten von selbst.
- Tests: `ArriveByDirectionTest` mit der echten, gekürzten Server-Antwort (`src/test/resources/plan_arrive_by_slow_direct.json`, dieselbe Datei wie auf iOS). Kein neuer Text, kein „What's new“-Eintrag, `versionName` unverändert. Nicht am Gerät getestet.

## Geschätztes Fahrzeug folgt dem Linienverlauf (2026-11-25, iOS Build 99 `TripProgress.position(path:)`, Publit#184)
- [x] `data/TripProgress.kt` `position(p, stops, path)`: Zwischen zwei Halten liegt das geschätzte Fahrzeug auf dem Linienverlauf der Fahrt statt auf der Luftlinie (ein Fernbus Wien–Venedig stand sonst mitten in der Steiermark). Der Verlauf gilt nur, wenn beide Halte höchstens 2 km davon entfernt und in ihrer Reihenfolge darauf liegen; sonst und ohne Verlauf bleibt die Luftlinie. Ein Halte-Index außerhalb der Liste gibt keine Position (vorher ein Absturz). Aufrufer mit Verlauf: Fahrtansicht (`TripScreen`), „Track vehicle“ (`VehicleTracking`), Live-Fahrt (`LiveTrip`). Wie auf iOS ohne Verlauf: die Prüfung „verpasst?“ in `TripGuide.check`; die geschätzten Fahrzeuge der Linienkarte (`LineDetail`) bleiben auf der Luftlinie.
- Tests: `VehicleOnShapeTest` (dieselben Fälle wie iOS `testPositionFollowsTheShape`, dazu Rückfall und Grenzen). Kein neuer Text, kein „What's new“-Eintrag, `versionName` unverändert. Nicht am Gerät getestet.

## Besserer Halt unterwegs (2026-11-25, iOS #179, Publit#110)
- [x] Live-Fahrt: Läuft alles nach Plan und man geht gerade zu einer Fahrt (der Fußweg hat laut Plan begonnen, bis zur Abfahrt bleiben mindestens 3 min), sucht Publit einmal je Fußweg von der eigenen Position zum Ziel (`TripAlternative.worthLooking`, `TripAlternative.faster` in `data/TripGuide.kt`, Port aus `CityGuide.swift`). Kommt ein Weg mindestens 3 min früher an als die Fahrt, wie sie steht, zeigt das Panel oben die Karte „Faster“ (`AlternativesCard` mit `offered`, in der Farbe eines Tipps) mit Linie, Abfahrt, Halt, Ankunft und „x min earlier than your trip“; „Switch“ wechselt wie bei den Alternativen. Dieselben Fahrzeuge wie die Fahrt gelten nicht als anderer Weg. Tests: `FasterWayTest`. Kein neuer Text (alle Schlüssel aus dem iOS-Katalog). Nicht am Gerät getestet.
- Anders als iOS: die Suche fragt ohne Ziel-Haltestelle (`PlanStops`) und ohne die zusätzlichen Live-Quellen an; die Karte der Alternativen bei „Missed it?“ usw. bleibt, wie sie war (ohne Vergleichszeile).

## Zu Fuß als echte Wahl (2026-11-26, iOS Build 97 `StreetComparison.walkIsAChoice`, `PlanModel.merge`, Publit#110)
- [x] `data/SmartRouting.kt` `StreetComparison.walk`, `streetMode`, `walkIsAChoice`, `merge`; `ui/PlanViewModel.kt`: Der reine Fußweg steht als Route in der Liste von Planen und „Where to now?“, wenn er etwa so schnell ist wie die schnellste Fahrt (höchstens 25 % länger), höchstens 10 min dauert oder wenn keine Fahrt von Tür zu Tür früher dort ist (Warten auf das Fahrzeug zählt mit; bei „Arrive by“: wenn man mit ihm später losgehen kann als mit jeder Fahrt). Ausgefallene Fahrten zählen nicht. Er steht in der Liste nach Zeit wie jede Route; die Karte zeigt „Walk · Strecke“ statt „Direct“. Der Fußweg erscheint nur einmal: steht er in der Liste, fehlt er unter „Other ways“ und als graue Zeile darunter. Nicht bei „Last“ (ein Fußweg ist keine Verbindung).
- Tests: `WalkChoiceTest` (dieselben Fälle wie iOS `FilterTests`, „Walking as a real choice“). Kein neuer Text (Schlüssel „Walk“ aus dem iOS-Katalog), kein „What's new“-Eintrag, `versionName` unverändert. Nicht am Gerät getestet.
- Anders als iOS: Findet die Suche gar keine Fahrt, bleibt der Fußweg die graue Zeile „x min walk“ unter der Liste (iOS listet ihn dann als einzige Route).

## Alle Routen auf einer Karte (2026-11-26, iOS Build 99 `CompareRoutesMapView`, `CompareMapView`, Publit#194)
- [x] `ui/RoutesMapScreen.kt`, `data/RoutesOnMap.kt`, Kartenknopf in `ui/PlanScreen.kt` (`routeResults`, neben „Route options“ und der Sortierung, nur wenn Routen gelistet sind): Planen zeigt alle gefundenen Routen auf einer Karte. Die gewählte Route liegt oben in ihren Linienfarben mit Start, Ziel und Umsteigepunkten, die anderen grau darunter. Die Zeile unter der Karte (Zeiten, Dauer, Umstiege) wählt die Route, „Show route“ öffnet sie; Zurück führt zur Liste. Zuerst gewählt ist die empfohlene Route, sonst die erste. Der Ausschnitt fasst alle Routen und bleibt beim Wechsel stehen.
- Tests: `RoutesOnMapTest` (Auswahl, Zeichenreihenfolge, Ausschnitt). Kein neuer Text (Schlüssel „Map“, „Routes“, „Show route“ aus dem iOS-Katalog), kein „What's new“-Eintrag, `versionName` unverändert. Nicht am Gerät getestet.
- Anders als iOS: nur in Planen, nicht in „Where to now?“ (dort steht weiter die Karte der ersten Route über der Liste).

## Abfahrten einer Haltestelle der Fahrt (2026-11-24, iOS #130)
- [x] Fahrtansicht: Das Menü einer Haltestelle hat „Departures“ und öffnet deren Abfahrtstafel (Station, sonst der Halt: `Place.boardId`); Zurück führt zur Fahrt. Jede offene Fahrtansicht behält ihre eigene Fahrt (`tripTargets` in `PublitApp`), auch wenn von der Tafel aus eine andere Fahrt geöffnet wurde. Tests: `TripStopDeparturesTest`. Kein neuer Text (Schlüssel „Departures“ aus dem iOS-Katalog). Nicht am Gerät getestet.

## Gestartete Fahrt immer in der Leiste, X beendet sie (2026-11-25, iOS Build 99 `LiveTripBar`, Publit#185)
- [x] `ui/PublitApp.kt` `LiveTripBar`, `data/TripStore.kt` `LiveBar.shown`: Eine gestartete Fahrt steht immer in der Leiste über den Tabs, auch wenn die Leiste für diese Fahrt vor dem Start mit dem X ausgeblendet wurde (sie lief sonst unsichtbar weiter: Live-Mitteilung, Erinnerungen). Die dunkle Leiste der gestarteten Fahrt hat jetzt ein X („End trip“ für TalkBack): Es beendet die Fahrt über `TripSession.stop`, nicht nur die Leiste. Bei einer nicht gestarteten Fahrt bleibt das X „Hide“. Tests: `LiveBarTest`. Kein neuer Text (Schlüssel „End trip“ aus dem iOS-Katalog), kein „What's new“-Eintrag, `versionName` unverändert. Nicht am Gerät getestet.
- Anders als iOS, offen: Eine von Hand gestartete Fahrt, die erst in mehr als 3 Stunden abfährt, zeigt Android weiter nicht in der Leiste (`TripStore.current` und die Leiste nehmen gestartete Fahrten erst ab 3 h vor Abfahrt; iOS zeigt sie seit dem 17.11. immer). Dieselbe Regel steuert die Live-Mitteilung, darum hier nicht mitgeändert.

## Verbindung selbst zusammenstellen, Ausgänge, Stationskarte (2026-11-24, iOS #142, #143, #170, Android 0.12.0)
- [x] „Go on another way“ (#142) und „Change somewhere else“ (#143) unter jeder Fahrt der Routendetails in Planen (`data/RouteBuilder.kt`, `ui/RouteChange.kt`): Wege weiter ab dem Einstieg; oder Umstieg an einen anderen Halt der Fahrt (aus der ganzen Fahrt, auch nach dem geplanten Ausstieg) bzw. an einen gesuchten Ort / Kartenpunkt. Tests: `RouteBuilderTest`. Anders als iOS: gebaute Routen tragen keine Teile (`builtFrom`), Live-Zeiten einer gebauten Route werden nicht teilweise aktualisiert; kein Abschnittsplaner.
- [x] Live-Fahrt: Umstiegszeile und Karte „nächster Umstieg“ nennen Zugteil und Ausgang („Front of the train · Exit B2“, `data/ExitAdvice.kt`, Port von `ExitAdvice.swift` ohne eigenen Ausgang wählen).
- [x] Stationskarte: Taste „Departures nearby“ unten führt zurück zur Umgebung (iOS #17).
- What's new Eintrag 6. Neue Strings in `tools/strings-android.json`, bis IOS_COMMIT Publit#172 enthält.

## Kalendertermine als Ziele (2026-11-24, iOS #150 und #169)
- [x] `data/CalendarTrips.kt` (Logik wie iOS `CalendarTrips.swift`), `location/CalendarSuggestions.kt` (CalendarContract.Instances, nur auf dem Gerät, `READ_CALENDAR` erst beim Einschalten), `ui/CalendarViews.kt`: Einladung bzw. „From your calendar“ in Plan, Hinweis „Leave by …“ über den Routen, Schalter in Einstellungen → Calendar.
- [x] Nur Termine mit eindeutigem Ort (Feedback 2026-11-24): Kartenpin, Adresse (Straße + Nummer, PLZ + Ort, „Name, Ort“), oder ein gespeicherter Ort (Arbeit/Zuhause in allen App-Sprachen, sonst Name eines gespeicherten Orts). „Betriebsversammlung“, „Raum 3“ usw. erscheinen nicht. Tests: `CalendarTripsTest`.
- [x] Termine auch in der Zielsuche und in Nearby (2026-11-25, Publit#181): Die Zielsuche in Planen listet sie unter „From your calendar“ (`PlaceSearch(onAppointment)`, nur für das Ziel); Nearby zeigt in der Karte mit „Where to now?“ die Zeile „Next appointment: …“ mit Uhrzeit und Ort, wenn der nächste Termin in den nächsten vier Stunden beginnt (`CalendarTrips.next`, `nearbyDetail`), und öffnet Planen mit der Route. Nearby liest die Termine beim Erscheinen neu (höchstens einmal je Minute). Ein Text in `tools/strings-android.json` („Next appointment: %@“, Übersetzungen aus dem iOS-Katalog), bis IOS_COMMIT ihn enthält. Tests: `CalendarTripsTest`. Nicht am Gerät getestet.

## Community-Wünsche aus iOS Build 100 (2026-11-23, Android 0.11.0)
- [x] Verbindungen speichern (#28): `SavedConnection` (`publit.connections.v1`), Stern in Planen wenn Von und Nach Orte sind, Abschnitt „Connections“ in Gespeichert mit „Way back“ und eigener Reihenfolge
- [x] Kurzbefehle-Widget (#6): `widget/ShortcutsWidget.kt` (Glance), Zuhause, Arbeit, dann gespeicherte Orte (max. 4), Links `publit://go/…` und `publit://place?…`; folgt den gespeicherten Orten (`PublitApplication`)
- [x] Wallet-Pässe (#20): `tickets/WalletPassImport.kt` (pass.json aus der ZIP, Codes inkl. UIC-Bytes, Felder, Farbe), im Ticket-Import und beim Öffnen einer .pkpass aus anderen Apps (Intent-Filter)
- [x] Eigene Kurzbefehle mit Symbol (#22): `SavedPlace.shortcut/symbol`, `ui/ShortcutSymbols.kt`, in Gespeichert (Home und Work), Nähe, Planen und Widget
- [x] Linie mit Richtung (#21): `SavedLine.directionId/headsign`, Linie und Fahrt speichern in der gezeigten Richtung
- [x] Widget „Abfahrten in der Nähe“ (#19): `widget/NearbyWidget.kt`, gespeicherte Haltestellen bis 600 m zuerst; Standort aus der App-Berechtigung (letzter bekannter Standort im Hintergrund)
- [x] Wear-Komplikation (#18): `wear/…/PublitComplication.kt` (SHORT_TEXT/LONG_TEXT): Countdown der laufenden Fahrt, sonst ein Tipp zu Publit
- [x] Um ein Ticket planen (#23/#24): Ticket-Detail „Plan around this ticket“ → Weg zum Start (Ankunft 10 min vor Abfahrt) oder weiter ab dem Ziel (`tickets/TicketPlan.kt`); kein Abschnittsplaner wie auf iOS

## Ticket-Links (2026-11-24, iOS #148, #151, #168)
- [x] „Buy ticket: …“ je Betreiber unter den Fahrt-Aktionen (`data/TicketLinks.kt`, `TicketLinksCard`): Feed-Link → Tarifseite → Website → bekannter Shop; Partnerprogramme eingebaut, aber leer (wie iOS).
- [x] Vorausgefüllte Suche: DB öffnet bahn.de mit Start, Ziel und Abfahrt; FlixBus sucht beim Tippen die Städte-IDs (nur Haltestellennamen an FlixBus) und öffnet die Shop-Suche. Ein Verbund-Shop (MVV) schlägt die DB-Suche.
- Offen: eigene Ticket-Apps verknüpfen, Partnerliste vom Ticket-Link-Dienst laden, Ticket-Shop im App-Kauf.

## Umstiegs-Chance: Schätzungen mit „≈“ und Prozent (2026-11-25, iOS Build 99 `SmartChangesSection`, Publit#186)
- [x] `data/SmartRouting.kt` `Change.percentLabel`, Umstiegs-Karte im Routendetail (`ui/PlanScreen.kt` `ChangesCard`): Ein geschätzter Umstieg zeigt „≈ NN %“ in der Farbe seiner Einschätzung (vorher keine Zahl), ein gemessener „NN %“ wie bisher. Fährt dasselbe Fahrzeug weiter, steht keine Zahl mehr da („Stay on board“ sagt es, wie iOS). Die Karte erscheint auf Android schon unabhängig vom Smart Routing. Tests: `ChangePercentLabelTest`. Kein neuer Text, kein „What's new“-Eintrag, `versionName` unverändert. Nicht am Gerät getestet.

## Ohne Fernzüge (2026-11-24, iOS #119)
- [x] Routenoptionen → „Without long-distance trains“ unter den Verkehrsmitteln (`RouteOptions.regionalOnly`, Port von `TransitFilter.swift`): Die Suche fragt keine Hochgeschwindigkeits-, Fern- und Nachtzüge an (wie bei den Tickets auch kein „RAIL“), und Routen mit einem Fernzug nach Name oder Betreiber fallen aus der Antwort (`RouteOptions.allows`, `filtersRides`). Gespeichert mit den übrigen Optionen; alte Optionen laden ohne den Schalter. Tests: `OwnTicketsTest`. Zwei Texte in `tools/strings-android.json` (Übersetzungen aus dem iOS-Katalog), bis IOS_COMMIT sie enthält. Nicht am Gerät getestet.

## Feedback 2026-11-16 (iOS PR #87)
- [x] Live-Fahrt: unter der Etappe keine Liste aller Etappen mehr; Tasten „Back to now“ und „Trip overview“; Etappenliste nur in der Übersicht
- [x] Karte je Etappe an ihrem Ort (Warten/Umstieg: Einstiegshalt); nur auf dem aktuellen Fußweg nahe dem Weg folgt sie dir (`walkWith`)

## Status 2026-10-30
- DONE: Coverage atlas (areas without timetable data) on the map, Plan, route details, Nearby and stops.
- DONE: Home/Work shortcuts in the Plan form; Nearby "Where to now?", route-here; settings on every tab; launch animation.
- DONE: Website screenshots (workflow "Website-Screenshots erstellen", `screenshots/README.md`): build type `screenshots` (demo data server on 10.0.2.2, no extra live sources, onboarding skipped), link `publit://map` opens the station map. Status: the workflow runs green on `native-android` (emulator Pixel 8 Pro screen, API 35, 4 views × DE/EN, framed + posters + WebP; also on `main` for "Run workflow"). The AVD lives in `~/.android/avd` (explicit `ANDROID_AVD_HOME`), checks use destination names, not the white-on-colour line badges that OCR cannot read.
- OPEN: siehe „Weiterhin offen“ oben (Stand 2026-11-16). Alte Liste:
  1. LiveTripView map-first port (StagePager/StageStrip, TripPanel, GuideMap, GuideStopRow, TransferCard) from `Sources/Views/LiveTripView.swift`.
  2. Load-time investigation (LiveOverlay budget per call, MapLibre init).
  3. Full iOS feature audit: GoNowView, LinesView/LineDetailView, SharedRouteView, ConnectionGuideView, RecentSearches, WalkThereRow, ArrivalUpdates, DataExport, Diagnostics, ServiceAlertsView, "Open in maps".
  4. Better satellite imagery: needs a decision and key from the owner (Google Maps SDK, MapTiler or Esri).

## iOS Build 82–84 nachgezogen (2026-11-16, Android 0.9.0, IOS_COMMIT 9848d21)
- [x] Von/Nach „Choose on map“ (#67): `ChooseOnMap.kt`, Adresse über MOTIS reverse-geocode (`MapPick`), PR #7
- [x] Abfahrt „Track vehicle“ mit Positionsquelle (#68): `VehicleTracking.kt`, `VehiclePositionSource`, PR #8
- [x] Live-Fahrt: kein zweiter Fahrzeugpunkt im Fahrzeug (7104c05): Port von `TripProgress.located` + `TripGuide.ridePosition` (Standort auf die Linie gelegt), PR #9
- [x] Aussteige-Erinnerung nach Standort (#69): `GetOffWatch.kt`, `notify/GetOffAlerts.kt` (`GetOffService`, Vordergrund-Dienst Typ location, nur während einer gestarteten Fahrt mit noch kommender Fahrt), Einstellung „Started trips“, „Next stop … · n stops to go“ in der Live-Mitteilung, PR #10. Anders als iOS läuft der Standort ab Fahrtbeginn (Android darf ihn später nicht aus dem Hintergrund starten). Play Console: Begründung für FOREGROUND_SERVICE_LOCATION nötig (Owner).
- [x] Fußweg-Navigation (#66): „Start walking navigation“, nächste Abbiegung über der Karte, Sprachknopf auf der Karte, „Follow my location“ (`PublitMap.onUserMove`), PR #11
- [x] Wischaktionen im Dunkelmodus (#64): Android hat Langdruck-Menüs statt Wischaktionen; „Remove“ dort rot, PR #12
- [x] Veralteter Abdeckungsatlas (#76): Atlas-Download von publit.eu wie `CoverageAtlasStore` (≤1×/20 h), Recheck ≤1×/h, Hinweis entfällt bei ≥8 Lokallinien, PR #12
- [x] Park & Ride statt 2 h Fußweg ohne Halt in Gehweite (iOS PlanModel), Hinweistext über den Routen, PR #13
- [x] UX-Feedback 2026-11-03 aus PR #3 (Fahrtansicht, Suchknopf, Zeitreihenfolge, ÖBB-Linien), PR #14; #3 geschlossen
- [x] Strings: IOS_COMMIT 9848d21, Android-eigene Texte in `tools/strings-android.json` (15 Sprachen), keine englischen Platzhalter mehr; CI läuft auch für PRs (PR #6)
- [x] What's new Release 3, versionName 0.9.0

## Weiterhin offen (ehrlich)
1. Live-Fahrt mit der Karte im Mittelpunkt wie iOS `LiveTripView`: Android hat die Karte mit Bottom-Sheet und Etappenkarten, aber nicht StagePager/StageStrip, TripPanel, GuideStopRow und die iOS-Kamera, die beim Gehen dem Standort folgt (Android zeigt den ganzen Fußweg, folgt nur mit „Turn the map with you“).
2. Ladezeiten: nicht untersucht (LiveOverlay-Budget pro Aufruf, MapLibre-Start auf älteren Geräten wie dem Mate 20 Lite). Neu hinzugekommen: Atlas-Download beim Start (im Hintergrund-Thread, ≤1×/20 h).
3. Vollständiger Abgleich mit iOS: nur per Textsuche gegen `docs/FUNKTIONEN.md` (Stand #44) und die Build-Commits; kein Schirm-für-Schirm-Vergleich. Bekannt fehlend: Fußweg-Umweg über Karten-App, „Choose on map“ auch im Von-Feld von Go Now (Android-Go-Now hat kein Von-Feld).
4. Nichts davon wurde auf einem echten Gerät getestet (nur Unit-Tests und CI-Build).
5. Besseres Satellitenbild (Entscheidung und Schlüssel vom Owner), Play-Upload-Key als CI-Secret, danach `Sources/` entfernen.

## iOS Build 82 (2026-11-16) – Meine Tickets
- [x] Routenoptionen → „My tickets“ (`OwnTicketsScreen`, `data/OwnTickets.kt`, Port von `OwnTicket.swift`): Deutschlandticket, BahnCard 100, KlimaTicket Ö, VOR MetropolRegion/Region, Jahreskarte Wien, KlimaTickets OÖ/Salzburg/Tirol/Steiermark/Kärnten/VMOBIL, GA; Mehrfachauswahl, gespeicherte Pässe am Titel erkannt.
- [x] Prüfung je Fahrt über Zugart und Land/Bundesland aus der Haltestellen-ID (`StopArea`); Suche ohne Modi, die kein Ticket abdeckt, Rest wird nach der Antwort gefiltert (`TransitousClient.plan`); Meldung, wenn keine Route abgedeckt ist. Gleiche Rohwerte wie iOS (`RouteOptions.tickets`).
- [x] What's new Release 2; Tests `OwnTicketsTest`.

## iOS Build 81 (2026-11-15)
- [x] Kompakte Umstiegskarte zwischen den Abschnitten im Routendetail (`TransferCard` in PlanScreen: „Change at …“ + Puffer-Kapsel, „Zeit · Steig → Zeit · Steig“, „Linie → Linie · Fußweg“)
- [x] Smart-Badges brechen nicht mehr um (FlowRow, Begründung rutscht bei Platzmangel darunter)
- [x] Community zuerst: `CommunityCard` ganz oben in den Einstellungen, Wunschliste (`WishesScreen`, publit.eu/api/wishes, gleiche Voter-ID-Regeln), Start-Bildschirm unter „General“
- [x] „What's new“ nach Updates (`WhatsNewDialog`, `data/Community.kt` `WhatsNew.entries`; bei jeder Android-Version mit sichtbaren Änderungen einen Eintrag ergänzen, `release` hochzählen), nicht bei Neuinstallation
- [x] Unterstützen (`SupportScreen`, `billing/SupportBilling.kt`, Play Billing 7): Abos 1,50/3/5/10/20/50 € monatlich zuerst, einmalig 3/5/10/20/50 €; gleiche Produkt-IDs wie iOS (`io.github.elija7580.publit.support.monthly.<Cent>` als Abo mit einem monatlichen Basis-Abo, `…support.tip.<Cent>` als In-App-Produkt, wird verbraucht). Produkte muss der Owner in der Play Console anlegen.
- IOS_COMMIT auf den iOS-Stand mit den neuen Strings gesetzt.

## Abgleich mit iOS docs/FUNKTIONEN.md (Stand #44, 2026-10-30)
Quelle: elija-7580/publit `docs/FUNKTIONEN.md`. Per Textsuche fehlende Funktionen in Android:
- [x] Live-Fahrt kartenzentriert inkl. Turn-by-turn (WalkRoute-Port aus MOTIS steps) und Kompass
- [x] Nearby: "Next trip" (Active trip = Live-Leiste)
- [x] Haltestelle: "Share departures"
- [x] LineDetail (Richtungen, Karte mit geschätzten Fahrzeugen, Halte) und LineTimetable (Tag)
- [-] Linienliste (LinesView): in iOS nirgends eingebunden, daher nicht portiert
- [x] Karte: "Data gaps", "Dropped pin", Leihrad "Available now"
- [x] "Recently searched" + "Clear history" (im Planer)
- [x] Plan: "Earlier connections", "Other ways" ("About as fast")
- [x] Plan: "Last" chip = tonight's last connection (`data/LastConnection.kt`, iOS `LastConnection.swift`, Publit #161): arrive by 4 a.m., departed rides dropped, "☾ Last connection" on the route that leaves last
- [x] GoNow: "Leave now / Leave in x min / Walk all the way" auf Routen vom Standort
- [x] Routendetail: "Feels like", "Remind me to get off"
- [x] Live-Leiste: "Open trip", "Start trip", "Hide", "Arrived"
- [x] Tickets: "Default ticket", "Show ticket"
- [x] Einstellungen: Zeitleisten, "How to read connections", "Open directions in", "Export my data", Diagnose
- [x] Teilen aus anderen Apps, publit://place, publit://go/home|work
- [x] Geteilte Routen und Haltestellen im iOS-Linkformat (https://publit.eu/open/#route?…), in beide Richtungen
- [x] Live-Karte: "Turn the map with you"

## Feedback 2026-10-30 (Test auf Gerät)
- [x] Nearby: "Where to now?", Home, Work öffnen Go Now (eigene Suche, Routenoptionen, Karte, Routen ab Standort) wie iOS
- [x] Live-Benachrichtigung wie die iOS Live Activity (Linie, Countdown, Gleis, "Then", Etappen mit Halten; Android 16 Live Update mit Fortschritt je Abschnitt; Show ticket, End trip)
- [x] Live-Leiste wie iOS (▶ Start, dunkle Live-Leiste mit Ring und Countdown, Hochwischen öffnet, Live-Zeiten alle 90 s)
- [x] Ortssuche: Home/Work ("Set Home/Work" wenn leer), Current location, Saved
- [x] Eigener Navigations-Stapel pro Tab (Tabs öffnen das Richtige, erneutes Tippen → oberste Seite, Zurück auf Tab-Start → In der Nähe); vorher teilten sich alle Tabs einen Stapel
- [x] Live-Fahrt: "Back to now" als Knopf über dem Panel
- [x] Nearby: Karte als Bildschirm, ganze Liste als Sheet darüber (startet halb, oben bleibt ein Kartenstreifen), „Where to now?“ als fester Kopf; Einstellungen, Standort und Stationskarte (mit Suche) als Knöpfe oben; abschaltbar unter Einstellungen → Nearby → Map, wie iOS PR #61 (`NearbyMap.kt`; Hinweistext bis zum nächsten IOS_COMMIT englisch)
- [x] Live-Fahrt: Ausgangsnummer beim Aufgang aus der U-Bahn ("Take exit B2", OpenStreetMap über Overpass, `StationExits`), wie iOS #8 (iOS-Strings kommen mit dem nächsten IOS_COMMIT-Update, bis dahin englisch)
- [x] Park & Ride wie iOS (`ParkAndRide.kt`, iOS Build 66 + PR #77): erst max. 15 min Fahrt, ist der nächste Bahnhof weiter als 5 min, zweite Suche bis nächster Bahnhof + 10 min (max. 25), damit ein zweiter Bahnhof an anderer Linie mitkonkurriert; „fast ganz hingefahren“ und weiter entfernte Bahnhöfe fallen raus, auch beim Nachladen. Der iOS-Fallback „kein Halt in Gehweite → Park & Ride vor 2 h Fußweg“ mit Hinweistext ist seit PR #13 drin

## iOS Build 87–88 nachgezogen (2026-11-17, Android 0.10.0): gemessene Umstiegs-Chancen, Warnungen, Lernen
Quelle: iOS PRs #92–#94 (`DelayHistory.swift`, `TransferWalk.swift`, `SmartRouting.swift`, `TripLearning.swift`, `ChangeWatch.swift`, `ChangeRiskNotifier.swift`).
- [x] `data/DelayHistory.kt`: Verspätungstabellen je Land von publit.eu (gzip, ≤1×/20 h je Land, nur Länder der geplanten Routen, alte Datei bleibt), Nachschlagen Halt → Linie → Betreiber → Verkehrsmittel, Prognosefehler nach Vorlauf.
- [x] `data/TransferWalk.kt`: Fußweg-Merkmale (Ebenen, Aufzüge, Gleiswechsel, Bahnhofswechsel, große Station) und `WalkModel` mit Unsicherheit – gleiche Startwerte und Formel wie iOS.
- [x] `SmartRouting.chance`: Faltung Zubringer-Ankunft + Fußweg ≤ Anschluss-Abfahrt, Live-Prognose, Ausfallquoten, Durchbindung (gleiche tripId; Android-Leg hat kein `interlineWithPreviousLeg`), Deckel bei wenigen Beobachtungen, Rückfall auf die alte Formel mit „Estimate“ statt Prozent. Quelle klein unter jedem Umstieg.
- [x] `data/TripLearning.kt`: „Learn from my trips“ (aus, nur auf dem Gerät, `files/trip-learning.json`, keine Spur), Bayes-Gehmodell, eigene Erfolgsquote; `ChangeWatch` (Schwelle 70 %, einmal je Umstieg, erneut bei −15 Punkten oder Ausfall, nie bei Durchbindung).
- [x] `notify/ChangeAlerts.kt`: Mitteilung mit Link `publit://alternatives?…` → Plan ab Umstiegshalt bzw. hier zum Ziel; Neuberechnung bei jedem Trip-Refresh und bei Standort-Fixen im `GetOffService` (läuft jetzt auch für „Learn from my trips“ von der ersten bis zur letzten Fahrt).
- [x] Einstellungen: „Learn from my trips“, „Change alerts“; Reset löscht auch das Gelernte.
- [x] Tests `ChangeChanceTest` mit denselben Vektoren wie Python/iOS (`test/resources/change-chance-vectors.json`, Kopie von `services/delay-history/tests/vectors.json` im iOS-Repo).
- Android-Grenzen: ohne gestartete Fahrt (Vordergrund-Dienst) rechnet Android nur bei Trip-Refreshs in der App und beim Live-Tick neu; Doze verzögert Alarme. Keine Server-Pushes.
- Strings: `upstream/IOS_COMMIT` auf den iOS-Stand mit den neuen Texten.

## Gespeicherte Adressen mit gleicher ID (2026-11-23, Issue #21, iOS #59 und #121)
- [x] `data/FavoritesStore.kt`: Regeln als reine Funktionen in `SavedPlaces` (`set`, `toggle`). Zwei Adressen mit derselben Geocoder-ID sind nur am selben Ort (unter 30 m) derselbe Platz; ist die ID vergeben, bekommt der neue Eintrag eine eigene (`<id>|<lat>,<lon>`, für Home/Work `home|…` bzw. `work|…` wie iOS `slotID`). Work ersetzt Home nicht mehr, weitere Adressen erscheinen, Speichern entfernt keine andere Adresse. Haltestellen wie bisher über die ID. Gespeicherte Daten bleiben, wie sie sind.
- [x] Tests `SavedPlacesTest` (dieselben Fälle wie iOS `CoreTests`).
- Offen: am Gerät prüfen (zwei Hausnummern derselben Straße speichern, eine als Work setzen). Kein „What's new“-Eintrag, `versionName` unverändert.

## Onboarding-Text ohne „across Europe“ (2026-11-23, iOS #137, PR #140)
- [x] `ui/SettingsScreen.kt`: erste Seite sagt „routes wherever you go“ statt „routes across Europe“, wie iOS. Publit plant überall, wo Transitous Daten hat.
- [x] Strings: der neue Satz steht mit 14 Übersetzungen (aus dem iOS-Katalog, Commit 0109af5) in `tools/strings-android.json`, bis der Katalog hier den iOS-Stand hat; dann gewinnt der Katalog von selbst.
- Kein „What's new“-Eintrag, `versionName` unverändert.

## Eigene Reihenfolge unter „Saved“ (2026-11-23, iOS #124, PR #154)
- [x] `data/FavoritesStore.kt`: `SavedOrder.moved` (wie iOS `FavoritesStore.moved`: nur Einträge einer Art tauschen untereinander die Plätze; Haltestellen, Orte, Home und Work bleiben eine gespeicherte Liste) und `SavedOrder.stepped` (ein Platz hoch oder runter); `FavoritesStore.moveStop/movePlace/moveLine`. Speicherformat unverändert, neue Einträge kommen weiter ans Ende.
- [x] `ui/SavedScreen.kt`: Linien, Haltestellen und Orte bekommen im Langdruck-Menü „Move up“ und „Move down“ (nur wo es einen Platz gibt). Anders als iOS kein Ziehen: Android hat hier Langdruck-Menüs, wie bei „Remove“.
- [x] Strings: „Move up“, „Move down“ mit 14 Übersetzungen in `tools/strings-android.json` (gibt es im iOS-Katalog nicht).
- [x] Tests `SavedOrderTest` (dieselben Fälle wie iOS `FavoritesOrderTests`, dazu ein Schritt hoch/runter und die Enden).
- Offen: am Gerät prüfen (drei Haltestellen speichern, die letzte nach oben schieben, App neu starten). Kein „What's new“-Eintrag, `versionName` unverändert.
- iOS #115 (Straße neben gleichnamiger Haltestelle in der Suche): nichts zu portieren, Android sucht nur über Transitous und führt keine zweite Quelle zusammen.

## Routendetail Layout A: Aktionsleiste unten, Tickets nach den Schritten (2026-11-24, iOS PR #170)
- [x] `ui/TripActions.kt`: `TripActionBar` ersetzt die Kachel-Karte `TripActions`: feste Leiste am unteren Rand (Fläche mit Haarlinie oben, über der Navigationsleiste), Speichern, Kalender, Teilen, Erinnerung als 48-dp-Quadrate (nur Symbol, TalkBack liest den Namen), daneben „Start trip“ in Tinte (zu Fuß: „Start“ mit Gehsymbol). Läuft die Fahrt: Teilen und roter Knopf „End trip“. Hinweise („Trip ended“, „We'll remind you at …“, Grund für gesperrten Start) klein über der Leiste.
- [x] `ui/PlanScreen.kt` `ItineraryDetail`: neue Plätze `tickets` (nach den Schritten, vor den Preisen) und `bar` (unter der Liste). Plan, „Where to now?“, geteilte Route und gespeicherte Fahrt nutzen sie; `TicketLinksCard` steht jetzt am Ende statt unter den Aktionen.
- Keine neuen Texte (alle Schlüssel gibt es im iOS-Katalog). Offen: am Gerät prüfen (lange Reise mit vielen Umstiegen, Fahrt starten und beenden). Kein „What's new“-Eintrag, `versionName` unverändert.

## Live-Fahrt Layout A und Einstellungen Layout A (2026-11-24, iOS PR #170)
- [x] `ui/LiveTrip.kt`: die Etappen-Chips (`StageStrip`) sind weg. Unter der Etappenkarte steht die nächste Umsteigekarte (`NextChangeCard`: wo, Minuten Puffer groß, Gleise, Linie, wie sicher); ein Tipp öffnet die Warte-Etappe. Die Zeitleiste „Trip overview“ steht immer im Sheet, jeder Umstieg als eigene Zeile (`LiveChangeRow`) zwischen den Fahrten. Keine „3/8“-Zähler mehr. Sheet-Höhe wächst um die Karte.
- Offen: Ausgänge der U-Bahn in der Umsteigezeile (iOS `ExitAdvice`) gibt es auf native-android noch nicht.
- [x] `ui/SettingsScreen.kt` (Kalender-Abschnitt aus #36 steht unter Reisen): Startseite mit Suche, Community-Karte und Kategorien (Allgemein, Reisen, Karte, Benachrichtigungen, Daten, Diagnose, Über); jede Kategorie ist eine eigene kurze Seite mit den Gruppen von vorher, Zurück führt zur Startseite. Die Suche findet jede Einstellung ohne Groß-/Kleinschreibung und Akzente (`SettingsCategory.search`).
- [x] Strings: „Search settings“ und „No settings match your search.“ mit 14 Übersetzungen aus dem iOS-Katalog in `tools/strings-android.json`, bis IOS_COMMIT den Stand von iOS #170 hat. Alle anderen Texte gibt es schon im Katalog.

## Design-Durchgang Tickets, Gespeichert, Station, Einstellungen, Community (2026-11-24, iOS PR #170)
- [x] Nebenzeilen in Grau (Fußnoten, Untertitel, Hinweise) mindestens 13 sp wie `footnote` auf iOS (docs/design/README.md §9), vorher 11–12 sp.

## Stationskarte flüssiger aus „In der Nähe“ (2026-11-24, iOS Build 102, Publit#173)
- [x] `ui/NearbyMap.kt`: das Sheet mit der Liste lässt sich jetzt ganz nach unten ziehen (`skipHiddenState = false`). Erst wenn es nach dem Loslassen unten liegt, öffnet sich die Stationskarte, nie mitten im Ziehen; ein kurzes Vibrieren, sobald Loslassen sie öffnen würde. Zurück auf „In der Nähe“ steht die Liste wieder auf halber Höhe und öffnet die Karte nicht erneut. Die Liste im Kartenmodus hat kein Ziehen-zum-Aktualisieren, also kein Konflikt wie auf iOS.
- [x] What's new Release 7, versionName 0.12.1. Strings: Titel aus dem iOS-Katalog (#173), Satz Android-eigen, beide mit 14 Übersetzungen in `tools/strings-android.json`.
- Offen: am Gerät prüfen.

## Hinweis auf lange Fußwege über den Routen (2026-11-24, iOS `Reach.longWalkNote`, Publit#178)
- [x] `data/StopGrouping.kt` `Reach.longestAccessWalk` und `Reach.longWalkNote` (Port von `Reach.swift`): längster Fußweg zur ersten oder von der letzten Haltestelle über alle Routen mit Fahrt; Rad, Roller und Auto zählen nicht, Routen nur zu Fuß auch nicht. `PlanViewModel.plan()` setzt die Zeile „These routes include a long walk: up to … min to or from the stop.“ über die Routen, wenn mit einem Fußweg-Limit über 30 min gesucht wurde (nichts im üblichen Umkreis gefunden, oder das Limit in den Routenoptionen steht höher) und der längste Fußweg über 30 min liegt. `PlanState.noteIsWalk`: Fußgänger-Symbol statt Auto. Anders als iOS: gemessen an den gezeigten Routen (nach Smart Routing, ohne Umwege), nicht an der rohen Antwort. Die Park-and-Ride-Zeile bleibt.
- Tests: `LongWalkNoteTest`. Kein neuer Text (Schlüssel aus dem iOS-Katalog), kein „What's new“-Eintrag, `versionName` unverändert. Nicht am Gerät getestet.

## Vom Fahrzeug aus planen (2026-11-26, iOS Build 108, Publit#192; Idee: BudapestGO der BKK Budapest)
- [x] `data/OnBoardPlan.kt` (Port von `OnBoardPlan.swift`): Position auf der Fahrt, Fahrt ausschneiden (Halte, Zeiten, Form), Suche ab dem nächsten Halt zur Echtzeit-Ankunft (`TransitousClient.plan(fromStop = …)`), gleiche Fahrt wird eine Fahrt ab dem zuletzt passierten Halt, sonst endet sie am nächsten Halt; spätere Routen ohne weniger Umstiege fallen weg. `core/Polyline.encode`.
- [x] Live-Zeiten: anders als iOS (dort `builtFrom`-Teile) trägt die ID `onboard:<base64 JSON>` Fahrt, Halte und die ID der geplanten Restroute; `TransitousClient.refresh` setzt die Route aus `/trip` und `refresh-itinerary` neu zusammen.
- [x] `ui/OnBoardPlanScreen.kt`, Eintrag „Plan from this vehicle“ in `TripScreen` (Karte unter „Track vehicle“), Route `onboard` in `PublitApp`; Speichern/Starten über `TripActionBar`. What's new Release 8, versionName 0.13.0. Texte aus dem iOS-Katalog (`upstream/IOS_COMMIT` auf den iOS-Merge von #192).
- Tests: `OnBoardPlanTest`. Offen: am Gerät prüfen.
- [x] Stationskarte (2026-11-27, Publit#198): Die Karte eines angetippten Fahrzeugs hat „Plan from this vehicle“, sobald seine Fahrt geladen ist (`client.trip`, einmal je Fahrzeug) und es noch nicht am letzten Halt ist (`OnBoardPlan.vehicleRide`); der Tipp öffnet denselben Schirm wie aus der Fahrtansicht. Anders als iOS (`VehicleTripView`): Android zeigt weiter die kleine Karte unten statt eines Blatts mit den nächsten Halten und dem Link zur Linie. Kein neuer Text, kein „What's new“-Eintrag, `versionName` unverändert. Nicht am Gerät getestet.

## Früher losfahren, Anschluss trotzdem erwischen (2026-11-27, iOS Build 109, Publit#196)
- [x] `data/CatchEarlier.kt` (Port von `CatchEarlier.swift`): erster Umstieg einer noch nicht begonnenen Route, der nicht mehr klappt oder unter 50 % liegt (z. B. weil `LiveOverlay` eine Verspätung von Wiener Linien/ÖBB nachträgt); Suche vom Start zum Bahnsteig des Anschlusses mit „Ankunft bis“ 2 min vor dessen Abfahrt (`PlanViewModel.catchEarlier`, Live-Zeiten über `TransitousClient.plan`); der späteste Weg mit sicheren Umstiegen (≥ 70 %) gewinnt, sonst der sicherste, wenn deutlich besser. `RouteBuilder.lead` hängt die bisherige Route ab dem Anschluss an.
- [x] Routendetails (`ItineraryDetail`, Plan und „Where to now?“): Karte „Still catch <Linie> · Leave x min earlier, at HH:MM · <Linie> at HH:MM“ über den Umstiegen; Tippen öffnet die gebaute Route. Anders als iOS: die Routenliste bekommt die Route nicht zusätzlich. What's new Release 9, versionName 0.14.0. Texte aus dem iOS-Katalog (`upstream/IOS_COMMIT`).
- Tests: `CatchEarlierTest`. Nicht am Gerät getestet.

## Verspätete Züge bleiben in der Liste (2026-11-27, iOS Build 110, Publit#197)
- [x] `data/LateTrains.kt` (Port von `LateTrains.swift`): Transitous plant Österreich nach Fahrplan und lässt Züge weg, deren Fahrplanzeit vorbei ist, auch wenn sie verspätet noch fahren. `PlanViewModel.plan()` sucht bei „Abfahrt“ (nicht „Ankunft bis“, nicht „Letzte“) parallel ab 30 min früher, Live-Zeiten über `TransitousClient.plan`; Routen, deren erste Fahrt vor der gesuchten Zeit fällig war, mindestens 1 min verspätet, nicht ausgefallen ist und noch nicht abgefahren ist, kommen nach Abfahrt sortiert dazu.
- Anders als iOS: Android aktualisiert die Routenliste nicht jede Minute, daher braucht es `LateTrains.carry` nicht. What's new Release 10, versionName 0.15.0. Texte aus dem iOS-Katalog (`upstream/IOS_COMMIT`).
- Tests: `LateTrainsTest`. Nicht am Gerät getestet.

## Linie einer Fahrt ohne Umwege über fremde Gleise (2026-11-27, iOS `LegShape`, Publit#114)
- [x] `data/LegShape.kt` (Port von `LegShape` in `TransitModels.swift`): Transitous zeichnet die Linie einer Fahrt entlang der Gleise aus OpenStreetMap; an großen Bahnhöfen verließ sie zwischen zwei Halten die Strecke und lief über andere Gleise (Paris, 27.11.2026: RER A Châtelet – Auber, 1,7 km auseinander, mit 14 km Linie; Métro 5 und 7 um Gare de l’Est). Bei Bahn, S-Bahn, U-Bahn und Tram wird das Stück zwischen zwei aufeinanderfolgenden Halten durch die gerade Verbindung ersetzt, wenn es mindestens 3,5-mal so lang ist wie die Luftlinie und mindestens 1 km länger. Angewandt in `TransitousClient.plan`, `refreshPlanned` und `trip`. Busse, Fähren und Fußwege bleiben, wie der Server sie liefert; die Linien der Stationskarte (`mapTrips`) sind nicht geändert.
- Tests: `LegShapeTest` mit den echten Antworten (`plan_paris_shape_detours.json`, dieselbe Datei wie auf iOS). Kein neuer Text, kein „What's new“-Eintrag, `versionName` unverändert. Nicht am Gerät getestet.

## Live-Zeiten aus der richtigen Richtung (2026-11-28, iOS Build 112 `LiveMatch.towards`, Publit#206)
- [x] `live/LiveSources.kt` `LiveMatch.towards` und `LiveMatch.direction` (Port aus `LiveSources.swift`): Die Abfahrtstafel eines Betreibers (Wiener Linien, ÖBB, search.ch, VRR …) führt beide Richtungen einer Linie, oft zur selben Minute. `LiveMatch.best` verglich nur Linie und Fahrplanzeit, eine Fahrt konnte so die Verspätung oder den Ausfall der Gegenrichtung bekommen. Ist die Richtung der Fahrt bekannt, zählen nur noch die Abfahrten mit der besten Übereinstimmung von Ziel und Richtung (3 gleicher Name, 2 einer enthält den anderen, 1 ein aussagekräftiges gemeinsames Wort); ähnelt kein Ziel der Richtung oder fehlt eines von beiden, bleibt alles wie bisher.
- [x] `LiveMatch.countdownMinutes`, `LiveMatch.delayMinutes` (iOS: `ACTVSource.countdown`, `SearchChSource.parseBoard`): ein Countdown außerhalb von 0 bis 1440 min und eine Verspätung von mehr als einem Tag gelten nicht als Zeit.
- Tests: `LiveDirectionTest` (die Fälle aus `StabilityAuditTests` von iOS). Kein neuer Text, kein „What's new“-Eintrag, `versionName` unverändert. Nicht am Gerät getestet.

## Gespeicherte Listen Eintrag für Eintrag (2026-11-28, iOS Build 112 `JSONFile.loadList`/`JSONFileRescue`, Publit#207)
- [x] `data/SavedLists.kt` (Port aus `JSONFileStore.swift`): Gespeicherte Fahrten, Tickets, Orte, Linien, Verbindungen und die gelernten Umstiege wurden ganz oder gar nicht gelesen. Ein Eintrag, den die App nicht lesen kann (beschädigt oder von einer neueren Version geschrieben), und der Speicher startete leer; die nächste Änderung schrieb das über die Datei. `SavedLists.decode` liest die Liste Eintrag für Eintrag und lässt nur den unlesbaren weg; `SavedLists.load` legt, wenn etwas nicht lesbar war, die Datei, wie sie war, als `<Name>.unreadable` daneben (eine Kopie je Datei, die neueste).
- [x] Verwendet in `TripStore` (`trips.json`), `PassStore` (`passes.json`), `TripLearning` und `FavoritesStore` (dort bleibt der alte Text in der Einstellung `<Schlüssel>.unreadable`). Eine Liste, die sich lesen lässt, verhält sich wie bisher, ohne Kopie.
- Anders als iOS: keine Meldung im Diagnose-Protokoll, wie viele Einträge wegfielen; die Kopie zeigt die App nirgends an.
- Tests: `SavedListsTest`. Kein neuer Text, kein „What's new“-Eintrag, `versionName` unverändert. Nicht am Gerät getestet.

## Eine unlesbare Route oder Abfahrt lässt die Antwort nicht mehr scheitern (2026-11-28, iOS Build 112 `LossyList`, Publit#208)
- [x] `data/TransitModels.kt` `LossyListSerializer` (Port von `LossyList` in `TransitModels.swift`): Die Antwort auf eine Routensuche oder Abfahrtstafel wurde als Ganzes gelesen; fehlte einer einzigen Route oder Abfahrt ein Feld, das die Schnittstelle zusagt, scheiterte alles („Unexpected response“ statt der übrigen Routen). `PlanResponse.itineraries`, `PlanResponse.direct` (`ItineraryListSerializer`) und `StopTimesResponse.stopTimes` (`StopTimeListSerializer`) werden jetzt Eintrag für Eintrag gelesen, ein unlesbarer Eintrag fällt weg. Was gar keine Liste ist, bleibt ein Fehler.
- Anders als iOS: die Zahl der übersprungenen Einträge wird nicht festgehalten.
- Tests: `TolerantAnswersTest`. Kein neuer Text, kein „What's new“-Eintrag, `versionName` unverändert. Nicht am Gerät getestet.

## Wallet-Pass: lange Nummern Ziffer für Ziffer (2026-11-28, iOS `PassJSON.Value`, Publit#216)
- [x] `tickets/WalletPassImport.kt` `numberText`: Ein Feldwert, den der Pass als Zahl statt als Text schreibt (Ticket- oder Buchungsnummer ohne Anführungszeichen), wurde als Kommazahl gelesen. Die behält nur die ersten 15 bis 17 Stellen (1234567890123456789 wurde 1234567890123456768), und über 2^63 blieb `toLong()` bei 9223372036854775807 stehen. Eine ganze Zahl wird jetzt Ziffer für Ziffer aus dem Text des Passes übernommen, beliebig lang (iOS: bis 20 Stellen); „42.0“ bleibt „42“, „12.5“ bleibt „12.5“. Ein Feld mit dem Wert `null` ist kein Wert mehr (vorher das Wort „null“).
- [x] `WalletPassImport.hex` (iOS Build 112, „Crashes on outside input“): Eine Ziffernfolge in der Farbe, die kein `Int` fasst (`rgb(99999999999, 0, 0)`), ließ das Einlesen des ganzen Passes scheitern; jetzt gibt es dann nur keinen Farbvorschlag.
- Tests: `WalletPassNumbersTest`. Kein neuer Text, kein „What's new“-Eintrag, `versionName` unverändert. Nicht am Gerät getestet.

## Stationskarte: Symbole und Verkehrsmittel-Filter je Verkehrsmittel richtig (2026-11-29)
- [x] `data/ModeStyle.kt` `ModeStyle.symbol` / `ModeSymbol` (wie `ModeStyle.symbol` auf iOS), `ui/Components.kt` `modeIcon`: Das Symbol kam aus der Filtergruppe, nicht aus dem Verkehrsmittel. Gehen, Rad und Auto (alles, was keine Gruppe hat) zeigten einen Zug, Flug, Rufbus/Taxi (ODM, RIDE_SHARING) und Sonstiges einen Berg. Jetzt je Modus: Gehen, Rad, Auto (auch ODM/Mitfahren), Bus (auch COACH, FLEX), Tram, U-Bahn, S-Bahn, Fähre, Flugzeug, Seilbahn/Standseilbahn (Berg wie bisher), Zug, sonst `DirectionsTransit`. Die Filter-Chips nehmen `ModeGroup.symbol` („Sonstiges“ = Seilbahn, nicht das Flugzeug seines ersten Modus).
- [x] `ModeGroup.apiModes`: MOTIS liest `RAIL` als HIGHSPEED/LONG_DISTANCE/NIGHT/REGIONAL **und SUBURBAN und SUBWAY** (`modes_to_clasz_mask.cc`), `METRO` als S-Bahn (alter Name von SUBURBAN vor API v5, `clasz_to_mode.cc`). „Nur Zug“ holte also S-Bahn und U-Bahn mit (bei Routen sichtbar, bei Abfahrten verdrängten sie die Züge aus den 40/60 Einträgen), „Nur Metro“ holte S-Bahn mit. Zug fragt jetzt nur die Zugklassen, Metro nur `SUBWAY`; „Sonstiges“ fragt auch `RIDE_SHARING`, das es auf dem Gerät schon zeigte.
- [x] `METRO` (alte Antworten) ist überall S-Bahn: Gruppe, Symbol, Farbe, Bezeichnung (`SmartRouting.spread`, Reihenfolge in `MapStation`).
- [x] `data/LiveMap.kt` `vehicles(…, filter)` / `shapes(…, filter)`, `ui/StationMapScreen.kt`: Der Filter wirkte nur beim Laden der Fahrzeuge. Bis zur nächsten Antwort (und 30 s lang, wenn die Abfrage scheiterte) fuhren die eben abgewählten Verkehrsmittel weiter über die Karte. Fahrzeuge und Linien werden jetzt auch beim Zeichnen gefiltert. `PublitMap.kt` unverändert.
- Anders als iOS (dort noch offen): iOS hat in `TransitFilter.swift` dieselben `RAIL`/`METRO`-Einträge und ordnet `METRO` der U-Bahn zu.
- Tests: `ModeMappingTest` (jeder MOTIS-Modus und die GTFS-route_types 0–12, 100–117, 200–209, 400–405, 700–716, 800, 900–906, 1000–1702 über die Zuordnung von nigiri/MOTIS: Symbol, Gruppe, Filter; jede Gruppe fragt genau die Fahrzeugklassen, die sie zeigt). Kein neuer Text, kein „What's new“-Eintrag, `versionName` unverändert. Nicht am Gerät getestet.

## Karte hängt beim Schließen nicht mehr (2026-11-29, Publit#187)
- [x] Die App nutzt die OpenGL-ES-Ausgabe von MapLibre (`org.maplibre.gl:android-sdk-opengl` 13.7.1, Katalogeintrag `maplibre-opengl`, gleiche Bibliothek und Lizenz BSD-2-Clause) statt der Vulkan-Ausgabe (`android-sdk`); `ui/PublitMap.kt` bleibt bei `textureMode(true)`. Die Uhr (`wear/`) bleibt bei `libs.maplibre`.
- Ursache: Compose hängt eine `AndroidView` beim Entfernen zuerst aus dem Fenster (`RemoveNode`) und ruft erst danach `onDispose` auf, `onPause`/`onStop`/`onDestroy` dort kamen also immer nach dem Aushängen. Beim Aushängen wartet MapLibre auf dem Hauptthread, bis sein Render-Thread die Oberfläche bzw. den Renderer abgebaut hat: bei der `TextureView` in `TextureViewRenderThread.onSurfaceTextureDestroyed` (Spur im Issue), bei der `SurfaceView` in `MapRenderer.onRendererReset` aus `SurfaceViewMapRenderer.onSurfaceViewDetached`. Mit Vulkan kam dieser Abbau im Emulator nicht zurück: im ANR des Zufallstests von PR #71 (`play`, Ereignis 57, mit `SurfaceView`) steckte der Render-Thread in `vkDestroyShaderModule` (`MapRenderer::resetRenderer`), während ein zweiter Render-Thread für die nächste Karte in `vkCreateSwapchainKHR` stand, beide im Vulkan des Emulators (gfxstream). Der Hauptthread wartete, Android meldete „Input dispatching timed out“.
- Erster Versuch (`SurfaceView` mit Vulkan, PR #71, erster Stand): beseitigt die Wartestelle der `TextureView`, hängt aber an der eigenen. Außerdem fand die Ansichtenprüfung die Stationskarte beim ersten Lauf nicht fertig. Deshalb zurück zur `TextureView` und weg von Vulkan.
- Nicht gewählt: Abbau in `AndroidView(onRelease = …)` (kommt in Compose ebenfalls erst nach dem Aushängen), neuere MapLibre-Version (13.8.0 nennt keinen Fix dafür).
- Offen: ob Vulkan auf echten Geräten ebenso hängt, ist nicht geprüft; beide beobachteten Hänger waren im Emulator. Keine geänderten Daten. Kein Unit-Test (Render-Thread und Fenster lassen sich in JVM-Tests nicht nachbilden); geprüft im Emulator-Zufallstest der Checks.

## Laufende Fahrt auf der Wear-OS-Uhr ohne Google-Dienste (2026-11-29, Publit#242)
Seit Publit#226 hat das Handy keine Google-Bibliothek mehr, also auch keinen Data Layer zur Uhr. Die Fahrt geht jetzt direkt über Bluetooth LE vom Handy zur gekoppelten Uhr, ohne Server und ohne Google-Dienste auf dem Handy.

Geprüfte Wege:
- **QR-Code oder Kurzlink, den die Uhr scannt:** umständlich (Kamera fehlt den meisten Uhren, Abtippen am Handgelenk), und die Uhr müsste die Fahrt danach selbst über Transitous verfolgen. Verworfen.
- **Nur eine Fahrt-Referenz (Trip-IDs, Halte) übertragen, die Uhr holt die Echtzeit selbst bei Transitous:** braucht auf der Uhr die ganze Fahrtlogik des Handys (`TripStatus`, `TripGuide`, Umstiege, Ausfälle) ein zweites Mal und eigenes Internet. Ohne Netz am Handy hat meist auch die Uhr keins (sie geht über das Handy ins Netz), es gewinnt also nichts, wenn das Handy offline ist. Verworfen.
- **Eigener Server, der die Fahrt weiterreicht:** widerspricht „kein neuer Server mit Nutzerdaten“. Verworfen.
- **CompanionDeviceManager:** hilft beim Starten im Hintergrund, braucht aber einen eigenen Kopplungsschritt in der App; Uhr und Handy sind schon gekoppelt. Für später, falls Android das Starten des Dienstes auf echten Geräten verweigert.
- **Gewählt: Bluetooth LE GATT, Handy als Server, Uhr als Client.** Das Handy hat den Zustand ohnehin (dieselben Daten wie die Live-Mitteilung, schon mit Echtzeit), Bluetooth braucht kein Internet: Ist das Handy kurz offline, rechnet es aus den gespeicherten Zeiten weiter und die Uhr bekommt das weiter. Ist das Handy außer Reichweite, behält die Uhr den letzten Stand (Countdowns laufen weiter) und sagt nach drei Minuten „Handy außer Reichweite · Stand hh:mm“.

So läuft es:
- `watchlink/src/…/WatchProtocol.kt` (von `app` und `wear` als zweiter Quellordner eingebunden, reines Kotlin): Dienst `7a0b3c1e-…-4f20` mit drei Merkmalen, alle nur über eine verschlüsselte Verbindung lesbar bzw. schreibbar (`PERMISSION_*_ENCRYPTED`): `REVISION` (lesen, Benachrichtigung; 4 Byte CRC32 der Fahrt, 0 = keine Fahrt), `CURSOR` (schreiben; welcher Block als Nächstes) und `STATE` (lesen; ein Block). Das JSON der Live-Mitteilung (`TripNotifications.showLive`, wie früher für den Data Layer) wird mit gzip gepackt und in Blöcke zu höchstens 512 Byte geteilt (Grenze eines GATT-Attributs); jeder Block nennt Revision, Nummer und Anzahl. `ChunkFetch.kt`: die Uhr liest Block für Block und beginnt neu, wenn sich die Fahrt mittendrin ändert (höchstens fünfmal). Eingaben werden geprüft: falsches Format, Lücken, falsche CRC und mehr als 256 kB entpackt werden verworfen.
- Handy: `watch/WatchLink.kt`, `watch/WatchLinkService.kt` (Vordergrund-Dienst Typ `connectedDevice` auf der Live-Mitteilung, wie `GetOffService`): GATT-Server und Werbung (nur die Dienst-UUID, kein Gerätename) nur während einer Fahrt und nur mit der Einstellung **Reisen → Wear-OS-Uhr → „Fahrten auf meiner Uhr zeigen“** (aus, bis man sie einschaltet; dann fragt Android nach „Geräte in der Nähe“). Antworten bekommen nur gekoppelte Geräte (zweite Sperre neben der Verschlüsselung). Eine unveränderte Fahrt weckt niemanden (gleiche Revision). Fahrtende: Revision 0, nach 3 s stoppt der Dienst.
- Uhr: `wear/PhoneLink.kt` meldet beim System eine stromsparende Suche nach der Dienst-UUID mit PendingIntent an (bleibt, wenn die App schläft; nach Neustart oder Update setzt `PhoneLinkBootReceiver` sie neu). Findet das System das Handy, startet `PhoneScanReceiver` den `PhoneLinkService` (Vordergrund, Typ `connectedDevice`, auf der Mitteilung der laufenden Fahrt), der nur das gekoppelte Handy verbindet, Änderungen abonniert und jede neue Revision nach `LiveTripStore` liest. Verbindung weg: erneut mit `autoConnect` (Android verbindet von selbst, wenn das Handy zurück ist). Stopp bei Revision 0, zehn Minuten nach der Ankunft, ohne Fahrt nach zwei Minuten ohne Handy, nach drei Fehlversuchen hintereinander oder wenn das Handy keinen Publit-Dienst (keine Fahrt) anbietet. Die Uhr fragt nach Bluetooth erst nach Tippen auf „Fahrten vom Handy“ in der Startliste; öffnen der App setzt die Suche ebenfalls neu.
- Neue Berechtigungen: Handy `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT` (Android 12+, Laufzeit, nur beim Einschalten), `BLUETOOTH`/`BLUETOOTH_ADMIN` (bis Android 11), `FOREGROUND_SERVICE_CONNECTED_DEVICE`; Uhr `BLUETOOTH_SCAN` (`neverForLocation`), `BLUETOOTH_CONNECT`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `RECEIVE_BOOT_COMPLETED`. Play Console: Begründung für den Vordergrund-Dienst `connectedDevice` (Handy und Uhr) nötig (Owner).
- Robustheit (nach Code-Review): Die Uhr führt genau eine GATT-Operation zur Zeit aus; eine Änderung, die währenddessen kommt, wird danach nachgelesen, nach jeder gelesenen Fahrt und einmal pro Minute fragt sie die Revision erneut ab (verpasste Benachrichtigungen fallen so auf). Zeitlimit 15 s je Operation (auch MTU und Dienstsuche). Nach „keine Fahrt“ ignoriert die Uhr 30 s lang Scan-Treffer; fremde Handys mit Publit starten nichts (nur gekoppelte). `PhoneLinkBootReceiver` setzt die Suche auch bei `ACL_CONNECTED` neu (Bluetooth war aus, Prozess beendet). Das Handy wirbt nach jeder getrennten Verbindung neu, stoppt bei ausgeschaltetem Bluetooth, prüft nach einem Neustart des Dienstes, ob noch eine Fahrt läuft, hält Rahmen und Revision als einen Stand und entfernt die Live-Mitteilung am Fahrtende selbst.
- Der Data-Layer-Empfänger `LiveTripService` auf der Uhr bleibt für ältere Handy-Builds mit Google-Diensten.
- Datenschutz: Während einer Fahrt sieht ein Bluetooth-Scanner in der Nähe, dass ein Gerät den Publit-Dienst anbietet (Adresse wechselt, Android nutzt private Adressen); den Inhalt bekommt nur die gekoppelte Uhr über die verschlüsselte Verbindung.
- Tests: `WatchProtocolTest` (Rahmen, Kompression, Zip-Bombe, Revisionen, Blöcke, falsche Köpfe), `WatchFetchTest` (Block für Block, Fahrt ändert sich mittendrin, Aufgeben, wann die Uhr weiter zuhört, wann der Stand alt ist), beide in `:app:testReleaseUnitTest`. Texte: Handy in `tools/strings-android.json` (14 Sprachen), Uhr in `wear/src/main/res/values*/strings.xml`. Kein „What's new“-Eintrag, `versionName` unverändert.
- Nicht am Gerät getestet (kein Emulator mit Bluetooth, keine Uhr): ob Android den Uhr-Dienst aus dem Scan-Ergebnis im Hintergrund starten lässt (sonst beim Öffnen der Uhr-App), ob die Wear-OS-Kopplung auch LE-Schlüssel hat (sonst fragt Android beim ersten Lesen einmal nach Kopplung), ob die Uhr im Scan die feste Adresse des gekoppelten Handys sieht (sonst Prüfung `bondState` anpassen), Wear OS 3 (Android 11): Suche im Hintergrund braucht dort Standort im Hintergrund, die Verbindung startet dann erst beim Öffnen der Uhr-App.

## Verbindungsliste: Tage als Datum mit Farbe, abgefahrene Verbindungen (Port aus iOS Publit#256)

- [x] Tageskopf in der Routenliste zeigt immer das Datum selbst („Sun, 29 Nov“, `Fmt.dayLabel`) statt „Gestern/Morgen“ bzw. des langen Datums, als farbiger Chip in der Farbe des Wochentags (`dayTint`, Mo blau … So rot, wie iOS `DayTint`); spannt die Liste mehrere Tage oder liegt nicht auf heute, hat jede Karte vor der Uhrzeit einen Punkt in dieser Farbe.
- [x] Schon abgefahrene Verbindungen (über „Earlier connections“ geladen) zeigen oben „Departed“ (neu in `tools/strings-android.json`) und sind blasser.
- [x] „Earlier/Later connections“ als mittige Kapsel mit gelbem Pfeil-Kreis (`MoreRoutesPill`, wie iOS `MoreRoutesButton`) statt Textknopf; Karten innen 10 dp statt 8 dp Abstand.
- Nicht übernommen: die 1.2-„What's new“-Story und die Kacheln im Plan-Formular (das Android-Formular ist anders aufgebaut). Nicht am Gerät getestet.

## Geführte Tour für neue Nutzer (2026-11-30, iOS #262)
- Port von `Sources/Views/Tour/GuidedTour.swift`, `TourOverlay.swift` und dem neuen `OnboardingView` (iOS PR #262).
- `ui/GuidedTour.kt`: `TourTarget`, `TourStep` (9 Schritte: Standort, Wohin jetzt, Live-Abfahrten, Karte, Planen, Live-Fahrt mit Mini-Demo, Tickets, Zuhause/Arbeit, fertig), `TourGuide` (Compose-State), `Modifier.tourTarget` (Lage über `boundsInRoot`), `TourOverlay` (Schleier mit Loch per EvenOdd-Pfad, gelber Ring, vier Blöcke fangen Taps außerhalb des Lochs ab, dunkle Karte mit Story-Balken, kleine Leiste während man das Element ausprobiert).
- `OnboardingScreen` (SettingsScreen.kt): zwei dunkle Seiten (Willkommen, Angebot der Tour). „Skip“ fragt den Standort sofort, die Tour fragt ihn im ersten Schritt. Einstellungen → About → „Take the tour“ startet sie erneut.
- Texte: Android-Varianten für Live-Fahrt (Benachrichtigung/Uhr statt Sperrbildschirm/Apple Watch) und Tickets („phone“ statt „iPhone“) sowie die neuen iOS-Texte in `tools/strings-android.json` (bis `upstream/IOS_COMMIT` sie enthält).
- Ungetestet auf dem Gerät; nur CI-Build.
