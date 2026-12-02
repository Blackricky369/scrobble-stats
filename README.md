# Scrobble Stats

**Your Last.fm statistics as a native Android app – serverless, private, no Google services.**

<p align="center">
  <a href="https://zapstore.dev/apps/com.scrobblestats.app"><b>⚡ Available on Zapstore</b></a>
  &nbsp;·&nbsp;
  <a href="../../releases/latest"><b>⬇ Download APK</b></a>
  &nbsp;·&nbsp;
  <a href="https://github.com/Blackricky369/scrobble-stats-fdroid"><b>F-Droid repository</b></a>
</p>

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

Use it for **statistics only**, or for **statistics and scrobbling** – you choose at the first start and can switch at any time.

## Features

- **Profile header** with registration date, days since joining and a live **"now playing"** banner with an animated equalizer
- **Key figures**: scrobbles, artists, albums, tracks – **compared with the previous period** (▲ / ▼)
- **Bubble chart** of your top artists (own circle packing, tap for details)
- **Listening timeline** as an area chart, **donut** of the artist share
- **Tag cloud** of your genres from Last.fm tags, weighted by your plays
- **Genre profile as a radar chart**: your genres vs. the average listener (worldwide or your country), with percentages
- **Streaks & milestones**: current and longest listening streak, your 1st, 100th, 1,000th scrobble …
- **Listening rhythm** by hour and weekday, **top albums** as a cover grid
- **Rankings** with search, sorting and rank changes (▲3 / ▼2 / NEW), **artist pictures** from Deezer (can be switched off)
- **Detail pages** for artists, albums and tracks: history, first/last play, top tracks, infos from Last.fm
- **Year in review** to swipe through and share as an image
- Periods: 7 days, this month, 30 / 60 days, 3 / 6 / 9 / 12 months, all time **and a custom range**
- **Home screen widget** (updates itself, optional live mode with playback controls), **export** of your complete history as CSV/JSON
- **Fast sync**: even 200,000 scrobbles in a few minutes, resumable
- **Other public profiles** with **music compatibility**
- **Scrobbling** (optional, off by default): music from the player apps you allow, by the Last.fm rule (half the track or 4 minutes), "now playing", duplicate detection, **offline queue** (view, correct, clear), automatic clean-up of "feat." / "Remastered"
- **♥ Love** and **playback controls** (play/pause, next, previous) in the "now playing" banner, the widget and on the **lock screen**
- **Song infos** under "now playing": Deezer (release date, BPM, gain, ISRC, contributors, label, genre, fans …), an on-device analysis of the preview (loudness in LUFS, peak, bass share, lowest tone) and Last.fm (tags, your plays, first play) – each switchable, cached offline
- **Recently played** with **search across your whole history**, **filters** (date, artist, album, play count) and **"on this day"**
- **Streaks page**: calendar heatmap, record, milestone forecast, badges, streaks per artist, optional evening reminder
- **Weekly report** as a notification on Sunday (optional), recently compared friends with favourites
- **New in 1.5:** **compare any two periods** (e.g. Jan–Mar 2025 vs. 2026, with rank changes and genres), **listening sessions** (length, start time, trend), **genre development** with sub-genres, a richer **year in review** (climbers, rediscoveries, genres per quarter, listening time from track lengths), **scrobble diagnosis** with clear reasons, **share cards**, covers from your player app (e.g. YouTube Music) everywhere, optional covers from **iTunes** and **MusicBrainz**, many features can be switched off, notes when your history is not fully synced yet
- **English & German** (follows the system language, can be changed), **screen reader support**
- AMOLED black or **light theme**, 8 accent colours, selectable periods, adjustable background sync, **settings backup/restore**, storage overview with "clear cache"

## Privacy

- **No Google Play Services**, no Firebase, no analytics – runs on stock Android and GrapheneOS
- **No own server**: the app only talks over HTTPS to the official Last.fm API, to the public Deezer API (song infos, artist pictures, covers, previews) and – only if you switch them on – to iTunes and MusicBrainz/Cover Art Archive (covers); every other host is blocked inside the app
- Your complete scrobble history is mirrored into a local Room database – every chart works offline
- API key, API secret and session key are encrypted with AES-256-GCM in the Android Keystore
- The optional live mode only reads title, artist, album, length and cover of the song that is playing (media session), never your notifications
- Errors are only logged locally (Settings → Storage → Log); nothing is sent automatically

## Installation

> Reproducible builds: the APK from the releases can be rebuilt bit for bit from the source code.

1. Install it (Android 13 or newer) in one of these ways:
   - **[Zapstore](https://zapstore.dev/apps/com.scrobblestats.app)** – with automatic updates
   - **APK** from the [releases](../../releases/latest)
   - **[Obtainium](https://obtainium.imranr.dev/)** with the address of this repository – with automatic updates
   - **Own F-Droid repository** for F-Droid, Neo Store, Droid-ify … – link and QR code at [scrobble-stats-fdroid](https://github.com/Blackricky369/scrobble-stats-fdroid), with automatic updates
2. Create a free Last.fm API account: <https://www.last.fm/api/account/create> (the app explains every step)
3. **Statistics only:** enter your username and API key – that's it.
4. **Statistics + scrobbling:** also enter the shared secret and sign in with **web login** (confirm in the browser) or **mobile login** (Last.fm password), then switch on scrobbling and choose your player apps in the settings.

You can connect the session or switch scrobbling on or off later in the settings at any time.

## Build it yourself

Requirements: JDK 17+, Android SDK with `platforms;android-37.2` and `build-tools;37.0.0`.

```bash
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew assembleRelease
```

The APK is then in `app/build/outputs/apk/release/`. Without your own `keystore.properties` it is built unsigned (sign it yourself to install it, e.g. with `apksigner`).

**Tests:** `./gradlew testDebugUnitTest`. The live tests against the Last.fm API (sync, statistics, screenshots) only run if a file `lastfm.properties` with `user=…` and `apiKey=…` is in the project folder (not checked in) or the environment variables `LASTFM_USER` / `LASTFM_API_KEY` are set.

## Tech

Kotlin · Jetpack Compose (Material 3) · Retrofit 3 / OkHttp 5 · Room · DataStore · WorkManager · Coil 3 ·
minSdk 33 (Android 13) · targetSdk 37 (Android 17)

```
app/src/main/java/com/scrobblestats/app/
  data/remote/     Last.fm API (Retrofit), signed auth/scrobble calls, Deezer API, iTunes/MusicBrainz covers, rate limits
  data/local/      Room database with aggregating SQL queries, scrobble queue, info cache, scrobble log
  data/            SyncEngine (incremental + resumable backfill), SyncWorker, StatsRepository, InsightsRepository,
                   TagRepository, TrackInfoRepository, ArtworkRepository, AudioAnalyzer, SecureStore (Keystore)
  scrobble/        Scrobble rules, PlaybackTracker, offline queue, ScrobbleWorker
  widget/          Widget, live mode (media sessions, controls, scrobbling, lock screen)
  ui/components/   Charts (Canvas): bubbles, timeline, donut, bars, radar, tag cloud, cover grid
  ui/screens/      Overview, Analysis, Rankings, Recent, Settings, setup
```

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

## License

[MIT](LICENSE). Data provided by Last.fm. This is not an official Last.fm app and is not affiliated with Last.fm Ltd.
