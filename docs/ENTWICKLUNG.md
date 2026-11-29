# Entwicklung & Releases

Anleitung für die Weiterentwicklung von Scrobble Stats – auch für eine neue Claude-Sitzung.
Geheimnisse (Signaturschlüssel, Last.fm-Testzugang) liegen **nicht** im Repository.

## Projekt in Kürze

- Native Android-App, Kotlin + Jetpack Compose (Material 3), minSdk 33, targetSdk 37, compileSdk 37.2
- AGP 9.5.3, Gradle 9.9.3, Kotlin 2.4.21, Room, DataStore, WorkManager, Retrofit 3/OkHttp 5, Coil 3
- Keine Google Play Services, kein eigener Server. Daten: lokale Room-Datenbank, Quellen: Last.fm API, Deezer API (Song-Infos)
- Netzwerk nur zu Last.fm und Deezer: `HostAllowlist` (AppContainer) blockiert jede andere Adresse – neue Hosts dort eintragen
- Sprachen: Englisch (`res/values`) und Deutsch (`res/values-de`) – neue Texte immer in **beiden** Dateien anlegen

```
app/src/main/java/com/scrobblestats/app/
  MainActivity.kt / MainViewModel.kt   Navigation, Zustand, Overlays (Detail, Rückblick, Freunde)
  data/remote/LastFmClient.kt          Alle Last.fm-Aufrufe inkl. track.scrobble/love/updateNowPlaying, globales Rate-Limit
  data/remote/DeezerClient.kt          Deezer: Suche, Track/Album/Künstler, Hörprobe (eigenes Rate-Limit)
  data/local/Database.kt               Room v3: Scrobbles, Tag-Cache, Scrobble-Warteschlange, Info-Cache; Migrationen 1→2→3
  data/SyncEngine.kt                   Sync: vorwärts + paralleler, fortsetzbarer Backfill (8 Zeitfenster)
  data/StatsRepository.kt              Statistiken, Detailseiten, Rückblick, Serien, Heute vor X Jahren, Wochenbericht, Suche
  data/TagRepository.kt                Schlagwortwolke, Genre-Profile, Durchschnitt aus Charts
  data/TrackInfoRepository.kt          Song-Infos (nur eingeschaltete Felder werden geladen), Offline-Cache
  data/AudioAnalyzer.kt                Hörprobe: Lautheit (BS.1770), Peak, Bass < 120 Hz, tiefster Ton (FFT)
  data/ReportWorkers.kt                Erinnerung am Abend, Wochenbericht (WorkManager)
  data/StorageManager.kt               Speicheranzeige, Aufräumen, „Cache leeren“ (Historie bleibt)
  scrobble/                            ScrobbleRules (Last.fm-Regel, Korrekturen), PlaybackTracker, Warteschlange, ScrobbleWorker
  widget/                              Homescreen-Widget (kompakt/hoch, Steuerung), Live-Modus (Medien-Sitzungen, Scrobbeln)
  ErrorLog.kt                          Lokales Fehlerprotokoll (files/errors.log), keine Analytics
  ui/components, ui/screens            Compose-Oberfläche, eigene Canvas-Diagramme; Theme: dunkel/hell (Amoled-Palette)
```

Wichtige Last.fm-Eigenheiten:
- `user.getRecentTracks`: `from` ist **inklusiv**, `to` ist **exklusiv**; max. 200 Einträge pro Seite.
- Last.fm kann echte Doppel-Scrobbles enthalten (gleiche Sekunde, Künstler, Song). Die Datenbank speichert sie
  absichtlich einmal (Unique-Index) – die lokale Zahl kann daher minimal unter Last.fms Gesamtzahl liegen.
- Rate-Limit ca. 5 Anfragen/s – der `RateLimiter` im `LastFmClient` gilt für alle Aufrufe der App.
- Scrobbeln: max. 50 pro `track.scrobble`, Zeitstempel höchstens ~14 Tage alt, nur Songs > 30 s
  (nach der Hälfte bzw. 4 Minuten). Benötigt Session-Key + API-Secret.
- Deezer: 50 Anfragen / 5 s, keine Anmeldung.

Datenbank-Änderungen: Version in `AppDatabase` erhöhen, `MIGRATION_x_y` schreiben, in `MIGRATIONS` eintragen und
in `MigrationTest` mit dem exakten alten Schema testen. Es gibt **keinen** zerstörenden Fallback mehr (nur beim Downgrade).

## Bauen

Voraussetzungen: JDK 17+, Android SDK mit `platforms;android-37.2` und `build-tools;37.0.0`.

```bash
echo "sdk.dir=/pfad/zum/android-sdk" > local.properties
./gradlew assembleDebug          # Debug-APK
./gradlew assembleRelease        # Release-APK (signiert nur mit keystore.properties, sonst unsigniert)
```

Signieren: `keystore.properties` + `release.keystore` ins Projektverzeichnis legen (aus der privaten Sicherung):

```
storeFile=release.keystore
storePassword=…
keyAlias=scrobblestats
keyPassword=…
```

Zertifikat-SHA-256 (muss bei jedem Release gleich bleiben):
`96ede7fef2145edff568397bc8c7cc63a4b91b5837e79017700de7bce38d25e6`

## Tests

```bash
./gradlew testDebugUnitTest lintDebug
```

Live-Tests gegen Last.fm, Robolectric-Datenbanktests und Screenshot-Tests laufen nur mit einer lokalen
`lastfm.properties` (nicht eingecheckt):

```
user=<eigener Last.fm-Name>
apiKey=<eigener API-Key>
bigUser=<optional: großes öffentliches Konto für den Sync-Großtest, z. B. RuyAmaro>
```

Screenshots landen in `app/build/screenshots/`, Store-Bilder in `app/build/showcase/`
(→ nach `assets/zapstore/` und `fastlane/metadata/android/en-US/images/phoneScreenshots/` kopieren).

## Release-Ablauf

1. `versionCode` +1 und `versionName` in `app/build.gradle.kts` erhöhen.
2. Changelog anlegen: `fastlane/metadata/android/{en-US,de-DE}/changelogs/<versionCode>.txt` (max. 500 Zeichen).
3. Tests + Lint grün, committen, pushen (GitHub Actions baut mit).
4. Signierte APK aus einer **frischen Kopie genau dieses Commits** bauen (die APK enthält die Commit-ID):
   ```bash
   git clone <repo> rel && cd rel && cp ../local.properties ../keystore.properties ../release.keystore .
   ./gradlew --no-build-cache assembleRelease
   ```
5. Reproduzierbarkeit prüfen: zweite Kopie in anderem Ordner **ohne** Schlüssel bauen, dann
   ```bash
   apksigcopier compare rel/app/build/outputs/apk/release/app-release.apk \
     --unsigned rel2/app/build/outputs/apk/release/app-release-unsigned.apk
   ```
   (Builds sind reproduzierbar dank `-dontobfuscate` und `-Dcom.android.tools.r8.deterministicdebugging=true`.)
6. GitHub-Release mit Tag `vX.Y.Z` auf `main`, Asset exakt `ScrobbleStats-X.Y.Z.apk`, Changelog DE/EN.
7. Zapstore: `zsp publish` (siehe unten). F-Droid erkennt neue Tags nach der Aufnahme automatisch.

## Zapstore

- Eintrag: https://zapstore.dev/apps/com.scrobblestats.app – Konfiguration in `zapstore.yaml`
- Werkzeug `zsp` (https://github.com/zapstore/zsp), Signatur über Nostr-Remote-Signer (Amber, `bunker://…`)
- Claim (Nachweis App ↔ Nostr-Konto) gültig bis **27.11.2028**, danach `zsp` (Assistent) erneut ausführen
- Veröffentlichen mit lokaler APK:
  ```bash
  SIGN_WITH='bunker://…' zsp publish --skip-preview zapstore.yaml
  ```
  (`release_source` auf die APK zeigen lassen; Zapstore zeigt `images` in umgekehrter Reihenfolge.)
- Nach dem Veröffentlichen die Verbindung in Amber löschen.

## F-Droid

- Erster Antrag (MR !59584) wurde geschlossen: Vorlage nicht ausgefüllt, App jünger als 3 Monate.
- Neuer Antrag frühestens **Ende Februar 2027**, Vorlage **vollständig** ausfüllen.
- Rezept-Vorlage: `metadata/com.scrobblestats.app.yml` in einem Fork von `fdroid/fdroiddata`
  (mit `Binaries` + `AllowedAPKSigningKeys`, `commit` = voller Hash). Vorher `fdroid lint` ausführen.
