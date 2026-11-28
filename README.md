# Scrobble Stats

**Deine Last.fm-Statistiken als native Android-App – serverlos, privat, ohne Google-Dienste.**

<p align="center">
  <a href="https://zapstore.dev/apps/com.scrobblestats.app"><b>⚡ Im Zapstore verfügbar / Available on Zapstore</b></a>
  &nbsp;·&nbsp;
  <a href="../../releases/latest"><b>⬇ APK herunterladen / Download APK</b></a>
</p>
*[English version below](#english)*

<p align="center">
  <img src="docs/screenshots/overview.png" width="24%" alt="Übersicht" />
  <img src="docs/screenshots/analysis.png" width="24%" alt="Analyse mit Schlagwortwolke" />
  <img src="docs/screenshots/rankings.png" width="24%" alt="Ranglisten" />
  <img src="docs/screenshots/setup.png" width="24%" alt="Einrichtung" />
</p>

## Funktionen

- **Profil-Header** mit Registrierungsdatum, Tagen seit Beitritt und Live-„Läuft gerade“-Banner mit animiertem Equalizer
- **KPIs**: Scrobbles (Ø pro Tag), Künstler (Entdeckungsrate), Alben, Songs
- **Bubble-Chart** der Top-Künstler (eigenes Circle-Packing, antippbar)
- **Hör-Verlauf** als Flächendiagramm (pro Tag / Woche / Monat, mit Scrubbing)
- **Donut-Diagramm** der Künstler-Verteilung mit Legende
- **Schlagwortwolke** deiner Genres & Stile – aus den Last.fm-Tags deiner Top-Künstler, gewichtet nach deinen Plays
- **Hör-Rhythmus** nach Uhrzeit (0–23 Uhr) und Wochentag
- **Top-Alben** als Cover-Raster mit Play-Badges
- **Ranglisten** (Künstler / Alben / Songs) mit Suche, Sortierung und Fortschrittsbalken
- Zeiträume: 7 / 30 / 60 Tage, 3 / 6 / 9 / 12 Monate, gesamte Zeit
- AMOLED-Schwarz, umschaltbares Farbschema (Neon-Blau / Rot), Pull-to-Refresh

## Datenschutz

- **Keine Google Play Services**, kein Firebase, keine Analytics – läuft auf Stock Android und GrapheneOS
- **Kein eigener Server**: Die App spricht nur per HTTPS mit der offiziellen Last.fm-API
- Die komplette Scrobble-Historie wird lokal in einer Room-Datenbank gespiegelt – alle Auswertungen funktionieren offline
- API-Key, API-Secret und Session-Key werden mit AES-256-GCM im Android-Keystore verschlüsselt

## Installation

1. Installieren (Android 13 oder neuer), auf einem dieser Wege:
   - **[Zapstore](https://zapstore.dev/apps/com.scrobblestats.app)** – mit automatischen Updates
   - **APK** aus den [Releases](../../releases/latest) herunterladen
   - **[Obtainium](https://obtainium.imranr.dev/)** mit der Adresse dieses Repositorys – mit automatischen Updates
2. Kostenlosen Last.fm-API-Key erstellen: <https://www.last.fm/api/account/create>
3. In der App Benutzername und API-Key eingeben – fertig

Optional kann in den Einstellungen eine Last.fm-Session (Mobile- oder Web-Login) verbunden werden; dafür wird das API-Secret des Keys benötigt.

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
  data/remote/     Last.fm-API (Retrofit), signierte Auth-Aufrufe
  data/local/      Room-Datenbank mit aggregierenden SQL-Abfragen
  data/            SyncEngine (inkrementell + fortsetzbarer Backfill), SyncWorker,
                   StatsRepository, TagRepository, SecureStore (Keystore)
  ui/components/   Diagramme (Canvas): Bubble, Verlauf, Donut, Balken, Schlagwortwolke, Cover-Raster
  ui/screens/      Übersicht, Analyse, Ranglisten, Einstellungen, Einrichtung
```

---

<a name="english"></a>
## English

**Scrobble Stats** is a native Android app (Kotlin + Jetpack Compose) for your Last.fm statistics.
It is completely serverless and free of Google Play Services: your full scrobble history is mirrored
into a local Room database and synced directly with the official Last.fm API over HTTPS, so every
chart works offline. Works on stock Android 13+ and GrapheneOS.

**Features:** profile header with live "now playing" banner · KPI tiles · bubble chart of top artists ·
listening timeline · artist share donut · personal **tag cloud** (Last.fm tags of your top artists,
weighted by your plays) · activity by hour and weekday · top album cover grid · searchable,
sortable rankings · 8 time ranges (7 days … all time) · AMOLED black theme with switchable accent.

**Install:** get it on [Zapstore](https://zapstore.dev/apps/com.scrobblestats.app), via Obtainium, or grab the APK from [Releases](../../releases/latest); then create a free API key at
<https://www.last.fm/api/account/create> and enter it together with your username.
The UI is currently in German.

**Build:** see *Selbst bauen* above – `./gradlew assembleRelease`.

## Lizenz / License

[MIT](LICENSE). Daten von Last.fm – dies ist keine offizielle Last.fm-App und steht in keiner Verbindung zu Last.fm Ltd.
*Data provided by Last.fm. This is not an official Last.fm app and is not affiliated with Last.fm Ltd.*
