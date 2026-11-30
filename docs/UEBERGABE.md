# Übergabe – Stand 30.11.2026 (Version 1.4.1 – Release)

Für eine neue Claude-Sitzung: zuerst `docs/ENTWICKLUNG.md` lesen, dann diese Datei.

## Wo wir stehen

- **1.4.0 ist veröffentlicht**: Tag `v1.4.0` = Commit `1155478be4107c68d199e3b0ef00173df5556bd8` (per Merge-Commit in `main`),
  GitHub-Release mit `ScrobbleStats-1.4.0.apk` (SHA-256 `6c361bcf…22239`), Zapstore versionCode 6 (zsp 2.1.0).
- Version im Code: **1.4.0 / versionCode 6**, Changelogs DE/EN liegen in `fastlane/metadata/android/*/changelogs/6.txt`.
- Alle 25 Punkte des 1.4-Plans sind umgesetzt (Liste unten). 101 Unit-Tests grün (inkl. Live-Tests,
  Screenshots), Lint 0 Fehler.
- Test-APK 4 (Korrekturen siehe Abschnitt „Test-APK 4“) vom Nutzer abgenommen → reproduzierbarer Release 1.4.0.
- Store-Texte (Zapstore, Fastlane) erklären beide Nutzungsarten: nur Statistiken oder Statistiken + Scrobbeln.
  Store-Texte immer auf **Englisch** (Zapstore), Fastlane zusätzlich Deutsch.

## Arbeitsweise mit dem Nutzer (wichtig)

1. Fehler beheben → **schnelle Test-APK** schicken: im Arbeitsordner `./gradlew assembleRelease`
   (mit `keystore.properties` + `release.keystore` → mit dem echten Schlüssel signiert, installiert sich
   über die vorhandene App, Daten bleiben). **Keine** frische Kopie / Reproduzierbarkeitsprüfung.
2. Erst wenn der Nutzer **komplett zufrieden** ist: Release nach `docs/ENTWICKLUNG.md`
   (frische Kopie, `--no-build-cache`, zweite Kopie ohne Schlüssel, `apksigcopier compare`),
   Commit-ID merken, Nutzer merged in `main` **ohne Squash/Rebase** (APK enthält die Commit-ID),
   GitHub-Release `v1.4.0` mit `ScrobbleStats-1.4.0.apk`, ggf. Zapstore.
3. Nutzer arbeitet nur am Handy, schreibt Deutsch, schickt Screenshots.

## 1.4.1 (Bilder, Sprachauswahl)

| Problem | Ursache → Lösung | Wo |
|---|---|---|
| Fast keine Bilder (Cover, Profilbilder) | Last.fm liefert Bilder seit Ende Nov. 2026 von **`lastfm-img.freetls.fastly.net`**, die `HostAllowlist` kannte nur `lastfm.freetls.fastly.net` → Muster `lastfm*.freetls.fastly.net` / `lastfm*.akamaized.net`, gesperrte Hosts landen im Protokoll („blocked host“), Live-Test `imageHostsAreAllowed` schlägt bei einem neuen CDN sofort an | `AppContainer.kt`, `LastFmClientLiveTest` |
| Bild lädt nicht (beliebiger Grund) | `Artwork` fällt bei Ladefehler automatisch auf die Deezer-Suche zurück (vorher nur ohne URL) | `ui/components/Common.kt` |
| Anleitung beim ersten Start nur auf Deutsch | Sprachauswahl (System/Deutsch/English) oben auf dem Anmeldebildschirm | `SetupScreen` |
| Deezer-Schalter wirkte erst nach und nach | `LocalArtworkEnabled`: aus → sofort keine Deezer-Bilder mehr, `resolve()` prüft den Schalter zuerst | `Common.kt`, `ArtworkRepository` |

Vom Nutzer mit Test-APK 2 abgenommen → reproduzierbarer Release 1.4.1 (versionCode 7), Tag `v1.4.1`.

## Nach 1.4.1

- **Eigene F-Droid-Quelle** eingerichtet (F-Droid, Neo Store, Droid-ify) – Ablauf siehe `docs/ENTWICKLUNG.md`.
- **Neue Store-Bilder** (10 Stück, Englisch + Deutsch) für Fastlane, Zapstore, README und die F-Droid-Quelle.
- Last.fm-Bild-CDN im Umbau: manche Bilder liefern auf einem Host noch 404 → `LastFmImageFallback`
  (`AppContainer.kt`) fragt dann den anderen Last.fm-Host. Kommt mit dem nächsten App-Release.
- Zapstore zeigt noch die alten Bilder – sie werden beim nächsten `zsp publish` mit übertragen.

## Release-Hinweise aus 1.4.0

- Diese Sitzung darf **keine Tags pushen** (403) und keine Releases anlegen: Der Nutzer erstellt das Release auf
  GitHub mit neuem Tag; **Target = Release-Branch** (steht auf dem Release-Commit), nicht `main`, wenn per Merge-Commit gemergt wurde.
- PR mit **„Create a merge commit“** mergen (kein Squash/Rebase), sonst ändert sich die Commit-ID in der APK.
- Zapstore: `zsp` aus github.com/zapstore/zsp bauen (`make build`, Ausführen braucht die ausdrückliche Erlaubnis des Nutzers),
  Arbeitsordner mit lokaler APK, `release_source: ./ScrobbleStats-X.Y.Z.apk`, `metadata_sources: []`;
  erst `zsp check` mit `SIGN_WITH` (Signer muss `npub18emk…037vc` sein, `authorized: true`), dann
  `zsp publish --skip-preview --commit <Hash>`. Nutzer bestätigt in Amber und löscht die Bunker-Verbindung danach.

## Bauumgebung (Cloud-Sitzung)

- Android-SDK fehlt anfangs: cmdline-tools nach `/opt/android-sdk` laden,
  `sdkmanager "platforms;android-37.2" "build-tools;37.0.0" "platform-tools"`, `local.properties` mit `sdk.dir`.
- Maven Central antwortet über den Proxy oft mit **429**: Gradle mit `--max-workers=1`
  `-Dorg.gradle.internal.repository.max.retries=10 -Dorg.gradle.internal.repository.initial.backoff=5000`
  in einer Schleife mit Pausen wiederholen, bis alles im Cache ist. (Einen anderen Spiegel per
  Init-Skript einzutragen wurde von der Sitzung blockiert – nicht nochmal versuchen.)
- Geheimnisse aus dem Archiv des Nutzers (`PRIVAT-GEHEIM`): `keystore.properties`, `release.keystore`,
  `lastfm.properties` ins Projektverzeichnis legen – **nie committen** (stehen in `.gitignore`).
- `apksigcopier` per `pip install apksigcopier`, `build-tools/37.0.0` in den `PATH`.

## Neu in 1.4.0 (Überblick, Details im Code)

| Bereich | Wo |
|---|---|
| Fix Genre-Netzdiagramm (Achse abwählbar) | `ui/components/RadarChart.kt` (`nextSelection`) |
| Eigenes Scrobbeln: Regeln, Korrekturen, Tracker pro **Medien-Sitzung** | `scrobble/ScrobbleRules.kt` |
| Warteschlange (Room v3), Senden in 50er-Paketen, Doppelte-Erkennung, sofortiges Senden | `scrobble/ScrobbleRepository.kt`, `ScrobbleWorker.kt` |
| Live-Modus: Anzeige, Steuerung, Scrobbeln, Rebind nach Updates | `widget/MediaWatcherService.kt`, `UpdateReceiver` in `ScrobbleWidget.kt` |
| Player-Apps: pro App „Steuern“ und „Scrobbeln“ | `SettingsRepository` (`controlBlocked`, `allowedPlayers`), `PlayersScreen` |
| Widget mit Steuerung (kompakt/breit/hoch, hell/dunkel) | `widget/ScrobbleWidget.kt`, `res/layout/widget_scrobbles*.xml` |
| Song-Infos (Deezer, Hörprobe, Last.fm), einzeln schaltbar, Offline-Cache | `data/TrackInfoRepository.kt`, `data/remote/DeezerClient.kt`, `data/AudioAnalyzer.kt`, `ui/components/NowPlaying.kt` |
| Tab „Zuletzt“, Suche, Heute vor X Jahren | `ui/screens/RecentScreen.kt`, `StatsRepository.onThisDay/search` |
| Serien-Seite, Abzeichen, Erinnerung, Wochenbericht | `ui/screens/StreaksScreen.kt`, `data/ReportWorkers.kt` |
| Einstellungen: heller Modus, Zeiträume, Sync-Abstand, Sicherung, Speicher, Protokoll | `ui/screens/SettingsExtras.kt`, `ui/theme/Theme.kt`, `data/StorageManager.kt`, `ErrorLog.kt` |
| Sitzungs-Anleitung + optionaler neuer API-Key | `SetupScreens.kt` (`SessionGuide`), `MainViewModel.mobileLogin/startWebAuth` |
| Netzwerk nur Last.fm + Deezer | `AppContainer.kt` (`HostAllowlist`) |

## Erkenntnisse aus den Handy-Tests

- Scrobbeln braucht eine **Last.fm-Sitzung** (API-Secret + Mobile-/Web-Login). Der Nutzer hatte anfangs
  nur den API-Key; jetzt verbunden, Scrobbeln mit TIDAL funktioniert (Test-APK 2/3).
- Last.fm zeigt den Secret nicht immer auf der Übersicht; Key und Secret müssen von **derselben**
  API-Anwendung stammen (sonst Fehler 13 „Ungültige Signatur“).
- Nach App-Updates war der Live-Modus nicht verbunden (Android bindet Notification-Listener nicht neu) →
  `LiveMedia.ensureBound()` (requestRebind) eingebaut, noch auf dem Handy zu bestätigen.
- Ohne Freigabe startete der Widget-Play-Knopf Audible → Steuerung nur noch für erlaubte Apps.

## Test-APK 4 (Rückmeldung zu Test-APK 3)

| Problem | Ursache → Lösung | Wo |
|---|---|---|
| „Zuletzt“: keine Cover bei selbst gescrobbelten Songs | Eigene Scrobbles wurden ohne Bild gespeichert, der Sync ignoriert vorhandene Zeilen (Unique-Index) → `fillImage` beim Sync, Cover vom gleichen Album beim Senden, einmalige Reparatur der letzten 14 Tage (`images_repaired_v1`) | `SyncEngine.store`, `ScrobbleRepository`, `ScrobbleDao.fillImage/fillImagesFromAlbums` |
| Ranglisten: keine Künstlerbilder | Last.fm liefert seit 2019 keine Künstlerbilder → Deezer-Suche (nur exakter Name), Cache in `info_cache` (Quelle `art`), Schalter „Bilder von Deezer“ | `data/ArtworkRepository.kt`, `Artwork(lookup = …)`, `LocalArtwork` |
| Kompatibilität zeigt 30 % bei 0 Scrobbles | Leeres Genre-Profil ergab 50 % Genre-Treffer → `compatibility()` gibt `null` unter 10 Scrobbles / ohne Genres, Hinweis „zu wenige Scrobbles“ | `StatsRepository.compatibility`, `CompatibilityCard` |
| Sitzung erst in den Einstellungen möglich | Neuer Anmeldebildschirm: Anleitung mit Links (API-Konto anlegen), Shared secret, Web-Login (automatischer Abschluss beim Zurückkehren) / Mobile-Login / nur Statistiken | `SetupScreen`, `MainViewModel.login/completeSetupWeb/onAppResumed` |
| Nach „Session trennen“ + neuer Anmeldung kein Scrobbeln bis Live-Modus aus/an | Ursache nicht eindeutig → Live-Modus startet beim Wiederverbinden der Sitzung selbst neu (`reconnect`), `ensureBound` nach jeder Anmeldung. **Auf dem Handy bestätigen.** | `MediaWatcherService.reconnect` |

## Offen / als Nächstes

1. Auf Rückmeldungen zu 1.4.0 warten. Nach „Session trennen“ + neuer Anmeldung bestätigen, dass Scrobbeln ohne
   Live-Modus aus/an funktioniert (Protokoll: „Last.fm session connected – live mode restarts“).
2. Kleinigkeiten (optional): Lint-Hinweise „PluralsCandidate“ bei einigen Texten.
3. README-Screenshots/Store-Bilder ggf. um neue Ansichten ergänzen
   (`ScreenshotTest` erzeugt sie bereits: `app/build/screenshots/de_10…de_18`, `en_10…en_18`).
4. F-Droid-Antrag frühestens Ende Februar 2027 (siehe Archiv `F-Droid/`), Rezept dann auf 1.4.0 aktualisieren.
