# Scrobble Stats

**Deine Last.fm-Statistiken als native Android-App – serverlos, privat, ohne Google-Dienste.**

<p align="center">
  <a href="https://zapstore.dev/apps/com.scrobblestats.app"><b>⚡ Im Zapstore verfügbar / Available on Zapstore</b></a>
  &nbsp;·&nbsp;
  <a href="../../releases/latest"><b>⬇ APK herunterladen / Download APK</b></a>
  &nbsp;·&nbsp;
  <a href="https://github.com/Blackricky369/scrobble-stats-fdroid"><b>F-Droid-Quelle / F-Droid repo</b></a>
</p>
*[English version below](#english)*

<p align="center">
  <img src="assets/zapstore/1.png" width="32%" alt="Overview with key figures and now playing" />
  <img src="assets/zapstore/2.png" width="32%" alt="Now playing with scrobbling, controls and song infos" />
  <img src="assets/zapstore/3.png" width="32%" alt="Rankings with artist pictures and rank changes" />
</p>
<p align="center">
  <img src="assets/zapstore/4.png" width="32%" alt="Recently played with covers and search" />
  <img src="assets/zapstore/5.png" width="32%" alt="Artist detail page" />
  <img src="assets/zapstore/6.png" width="32%" alt="Comparing two periods with rank changes" />
</p>
<p align="center">
  <img src="assets/zapstore/7.png" width="32%" alt="Genre profile radar chart compared with the average listener" />
  <img src="assets/zapstore/8.png" width="32%" alt="Genre development over time" />
  <img src="assets/zapstore/9.png" width="32%" alt="Year in review" />
</p>
<p align="center"><img src="docs/screenshots/widget.png" width="60%" alt="Home screen widget" /></p>

## Funktionen

- **Profil-Header** mit Registrierungsdatum, Tagen seit Beitritt und Live-„Läuft gerade“-Banner mit animiertem Equalizer
- **KPIs**: Scrobbles, Künstler, Alben, Songs – mit **Vergleich zum Vorzeitraum** (▲ / ▼)
- **Bubble-Chart** der Top-Künstler (eigenes Circle-Packing, antippbar)
- **Hör-Verlauf** als Flächendiagramm, **Donut** der Künstler-Verteilung
- **Schlagwortwolke** deiner Genres aus Last.fm-Tags, gewichtet nach deinen Plays
- **Genre-Profil als Netzdiagramm**: deine Genres im Vergleich zum Durchschnitt (weltweit oder dein Land), mit Prozentangaben
- **Serien & Meilensteine**: aktuelle und längste Hör-Serie, dein 1., 100., 1.000. Scrobble …
- **Hör-Rhythmus** nach Uhrzeit und Wochentag, **Top-Alben** als Cover-Raster
- **Ranglisten** mit Suche, Sortierung und Rangänderungen (▲3 / ▼2 / NEU), **Künstlerbilder** von Deezer (abschaltbar)
- **Detailseiten** für Künstler, Alben und Songs: Verlauf, erstes/letztes Hören, Top-Songs, Infos von Last.fm
- **Jahresrückblick** zum Durchwischen und als Bild teilen
- Zeiträume 7 / 30 / 60 Tage, 3 / 6 / 9 / 12 Monate, gesamte Zeit **und eigener Zeitraum**
- **Homescreen-Widget** (aktualisiert sich selbst, optionaler Live-Modus), **Export** der kompletten Historie als CSV/JSON
- **Schneller Sync**: auch 200.000 Scrobbles in wenigen Minuten, fortsetzbar
- **Andere öffentliche Profile** ansehen, inklusive **Musik-Kompatibilität**
- **Selbst scrobbeln** (optional): Musik von freigegebenen Playern nach der Last.fm-Regel (halbe Songlänge oder 4 Minuten), „Läuft gerade“, Erkennung doppelter Scrobbles, **Offline-Warteschlange** (ansehen, korrigieren, löschen), automatische Korrektur von „feat.“/„Remastered“
- **♥ Lieben** und **Musiksteuerung** (Play/Pause, Weiter, Zurück) im „Läuft gerade“-Banner und im Widget
- **Song-Infos** unter „Läuft gerade“: Deezer (Erscheinungsdatum, BPM, Gain, ISRC, Mitwirkende, Label, Genre, Fans …), Auswertung der Hörprobe auf dem Gerät (Lautheit in LUFS, Spitzenpegel, Bass-Anteil, tiefster Ton) und Last.fm (Tags, deine Plays, erstes Hören) – jede Info einzeln schaltbar, offline gespeichert
- **„Zuletzt gehört“** mit **Suche in der ganzen Historie** und **„Heute vor X Jahren“**
- **Serien-Seite**: Kalender-Heatmap, Rekord, Meilenstein-Prognose, Abzeichen, Serien pro Künstler, optionale Erinnerung am Abend
- **Wochenbericht** als Benachrichtigung am Sonntag (optional), zuletzt verglichene Freunde mit Favoriten
- **Neu in 1.5:** **Zeiträume frei vergleichen** (z. B. Jan–März 2025 vs. 2026, mit Rangänderungen und Genres), **Hörsessions** (Dauer, Startzeit, Entwicklung), **Genre-Entwicklung** mit Untergenres, erweiterter **Jahresrückblick** (Aufsteiger, Wiederentdecktes, Genres pro Quartal, Hörzeit aus Songlängen), **Scrobble-Diagnose** mit verständlichen Gründen, **Verlauf filtern** (Datum, Künstler, Album, Häufigkeit), **Teilen-Karten**, Zeitraum **„Dieser Monat“**, **„Läuft gerade“ auf dem Sperrbildschirm**, Cover der Player-App (z. B. YouTube Music) überall, optional Cover von **iTunes** und **MusicBrainz**, viele Funktionen einzeln abschaltbar, Hinweise auf unvollständig synchronisierte Daten
- **Deutsch & Englisch** (folgt der Systemsprache, umschaltbar), **Screenreader-Unterstützung**
- AMOLED-Schwarz oder **heller Modus**, 8 Akzentfarben, wählbare Zeiträume, einstellbarer Hintergrund-Sync, **Einstellungen sichern/wiederherstellen**, Speicher-Übersicht mit „Cache leeren“

## Datenschutz

- **Keine Google Play Services**, kein Firebase, keine Analytics – läuft auf Stock Android und GrapheneOS
- **Kein eigener Server**: Die App spricht nur per HTTPS mit der offiziellen Last.fm-API, – für Song-Infos und Künstlerbilder – mit der öffentlichen Deezer-API und nur wenn eingeschaltet mit iTunes und MusicBrainz/Cover Art Archive (Cover); alle anderen Adressen sind in der App gesperrt
- Die komplette Scrobble-Historie wird lokal in einer Room-Datenbank gespiegelt – alle Auswertungen funktionieren offline
- API-Key, API-Secret und Session-Key werden mit AES-256-GCM im Android-Keystore verschlüsselt
- Der optionale Live-Modus liest nur Titel, Interpret, Album und Länge des gerade laufenden Songs (Medien-Sitzung), niemals Benachrichtigungen
- Fehler werden nur lokal protokolliert (Einstellungen → Speicher → Fehlerprotokoll), nichts wird automatisch gesendet

## Installation

> Reproduzierbare Builds: Die APK aus den Releases lässt sich bitgenau aus dem Quellcode nachbauen.

1. Installieren (Android 13 oder neuer), auf einem dieser Wege:
   - **[Zapstore](https://zapstore.dev/apps/com.scrobblestats.app)** – mit automatischen Updates
   - **APK** aus den [Releases](../../releases/latest) herunterladen
   - **[Obtainium](https://obtainium.imranr.dev/)** mit der Adresse dieses Repositorys – mit automatischen Updates
   - **Eigene F-Droid-Quelle** für F-Droid, Neo Store, Droid-ify … – Link/QR-Code unter [scrobble-stats-fdroid](https://github.com/Blackricky369/scrobble-stats-fdroid), mit automatischen Updates
2. Kostenlosen Last.fm-API-Zugang erstellen: <https://www.last.fm/api/account/create> (die App erklärt jeden Schritt)
3. In der App Benutzername, API-Key und Shared secret eingeben und **Web-Login** (Bestätigung im Browser) oder **Mobile-Login** (Last.fm-Passwort) wählen – danach kann die App sofort scrobbeln

Nur Statistiken ohne Scrobbeln? Dann reichen Benutzername und API-Key; die Anmeldung lässt sich später in den Einstellungen nachholen.

## Selbst bauen

Voraussetzungen: JDK 17+, Android SDK mit `platforms;android-37.2` und `build-tools;37.0.0`.

```bash
echo "sdk.dir=/pfad/zum/android-sdk" > local.properties
./gradlew assembleRelease
```

Die APK liegt danach unter `app/build/outputs/apk/release/`. Ohne eigene `keystore.properties` wird sie unsigniert gebaut (zum Installieren selbst signieren, z. B. mit `apksigner`).

**Tests:** `./gradlew testDebugUnitTest`. Die Live-Tests gegen die Last.fm-API (Sync, Statistiken, Screenshots) laufen nur, wenn eine Datei `lastfm.properties` mit `user=…` und `apiKey=…` im Projektordner liegt (wird nicht eingecheckt) oder die Umgebungsvariablen `LASTFM_USER` / `LASTFM_API_KEY` gesetzt sind.

## Technik

Kotlin · Jetpack Compose (Material 3) · Retrofit 3 / OkHttp 5 · Room · DataStore · WorkManager · Coil 3 ·
minSdk 33 (Android 13) · targetSdk 37 (Android 17)

```
app/src/main/java/com/scrobblestats/app/
  data/remote/     Last.fm-API (Retrofit), signierte Auth-/Scrobble-Aufrufe, Deezer-API, Rate-Limits
  data/local/      Room-Datenbank mit aggregierenden SQL-Abfragen, Warteschlange, Info-Cache
  data/            SyncEngine (inkrementell + fortsetzbarer Backfill), SyncWorker,
                   StatsRepository, TagRepository, TrackInfoRepository, AudioAnalyzer, SecureStore (Keystore)
  scrobble/        Scrobble-Regeln, PlaybackTracker, Offline-Warteschlange, ScrobbleWorker
  widget/          Widget, Live-Modus (Medien-Sitzungen, Steuerung, Scrobbeln)
  ui/components/   Diagramme (Canvas): Bubble, Verlauf, Donut, Balken, Schlagwortwolke, Cover-Raster
  ui/screens/      Übersicht, Analyse, Ranglisten, Einstellungen, Einrichtung
```

---

<a name="english"></a>
## English

**Scrobble Stats** is a native Android app (Kotlin + Jetpack Compose) for your Last.fm statistics.
It is completely serverless and free of Google Play Services: your full scrobble history is mirrored
into a local Room database and synced directly with the official Last.fm API over HTTPS, so every
chart works offline. Song infos come from the public Deezer API, optional covers from iTunes and MusicBrainz; every other host is blocked. Works on stock Android 13+ and GrapheneOS.

**Features:** live "now playing" banner · key figures compared with the previous period ·
bubble chart of top artists · listening timeline · artist share donut · personal **tag cloud** ·
**genre radar vs. the average listener** · listening rhythm by hour and weekday · top album cover grid · rankings with rank changes ·
**detail pages** for artists, albums and tracks · **year in review** to share · custom date ranges ·
artist pictures from Deezer (optional) · home screen **widget** with live mode · **export** as CSV/JSON · other public profiles with **music compatibility** · streaks & milestones · fast parallel sync · English & German ·
screen reader support · AMOLED black or **light theme** with 8 accent colours ·
**scrobble yourself** (optional, Last.fm rules, now playing, duplicate check, offline queue, player choice, auto-correct) ·
**♥ love** and **playback controls** in the banner and widget · **song infos** from Deezer, Last.fm and an on-device analysis of the preview
(loudness, peak, bass share, lowest tone), each switchable and cached offline · **recently played** with **search** and **on this day** ·
streaks page with calendar heatmap, badges and evening reminder · weekly report · settings backup · storage overview ·
**new in 1.5:** **compare any two periods** (rank changes, genres) · **listening sessions** · **genre development** with sub-genres ·
richer **year in review** (climbers, rediscoveries, genres per quarter, listening time from track lengths) · **scrobble diagnosis** ·
**history filter** (date, artist, album, play count) · **share cards** · "this month" · **lock screen controls** ·
covers from your player app (e.g. YouTube Music) everywhere · optional covers from iTunes and MusicBrainz · many features can be switched off.

**Install:** get it on [Zapstore](https://zapstore.dev/apps/com.scrobblestats.app), from the [own F-Droid repository](https://github.com/Blackricky369/scrobble-stats-fdroid) (F-Droid, Neo Store, Droid-ify …), via Obtainium, or grab the APK from [Releases](../../releases/latest); then create a free API account at
<https://www.last.fm/api/account/create> (the app guides you through it) and enter username, API key and shared secret – web or mobile login
connects the session for scrobbling right away. For statistics only, username and API key are enough.
The app is available in English and German.

**Build:** see *Selbst bauen* above – `./gradlew assembleRelease`.

## Support the project

Scrobble Stats is free, open source and has no ads or tracking. If you enjoy the app and want to support its development, you can send a tip:

**Bitcoin (on-chain)**
```
bc1pcz0aeza368r6cjfj28nyee83ueds93xk5lw5u56msf9x40657pmqnjq2y7
```

**Lightning**
```
magentagecko25@primal.net
```

Thank you! ⚡

## Lizenz / License

[MIT](LICENSE). Daten von Last.fm – dies ist keine offizielle Last.fm-App und steht in keiner Verbindung zu Last.fm Ltd.
*Data provided by Last.fm. This is not an official Last.fm app and is not affiliated with Last.fm Ltd.*
