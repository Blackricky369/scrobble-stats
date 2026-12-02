# Übergabe – Stand 02.12.2026 (Version 1.5.0 veröffentlicht)

Für eine neue Claude-Sitzung: zuerst `docs/ENTWICKLUNG.md` lesen, dann diese Datei.

## Release 1.5.0 (veröffentlicht am 02.12.2026)

- Tag `v1.5.0` = Commit `da07f993dc22925759ef82470fe79b3d25636a5f` (per Merge-Commit in `main`, PR #6 → `e39156b`)
- GitHub-Release mit `ScrobbleStats-1.5.0.apk`, SHA-256 `447da0feacfe5c318e8bdc2dc4b6803a2c3ceb681456a89dd5cfd048b74e9073`,
  Zertifikat `96ede7fe…25e6`, reproduzierbar (`apksigcopier compare` ok)
- F-Droid-Quelle: 1.4.0, 1.4.1, 1.5.0 (PR scrobble-stats-fdroid#1, live geprüft)
- Zapstore: veröffentlicht (siehe unten)
- Datenbank jetzt **Room v5**

### Zapstore 1.5.0
- Veröffentlicht am 02.12.2026 (versionCode 8, `--commit da07f99…`, zsp aus Quellcode `6c6f8f8`), `zsp check` zeigt published_version_code 8.
- Release-Notizen für Zapstore und GitHub: **vollständige** Liste (Neu / Verbessert / Behoben); der Fastlane-Changelog `8.txt`
  ist wegen der 500-Zeichen-Grenze nur eine Kurzfassung.
- Amber/Bunker: Die Anfragen müssen innerhalb von 30 s bestätigt werden (`bunkerTimeout`) – `zsp check` im Hintergrund
  wiederholen, bis `authorized: true`, dann `zsp publish`. Nutzer löscht die Bunker-Verbindung danach.

## 1.5.0 (versionCode 8) – Entwicklung

- Arbeits-Branch `claude/wizardly-gauss-p0kuvo` (von `main` nach 1.4.1). **Veröffentlicht wird erst, wenn der Nutzer es ausdrücklich sagt.**
- Nutzer wollte keine Zwischen-APKs, sondern eine komplette Test-APK mit allem.
- Alles aus Teil A (11 Punkte) und Teil B (Roadmap) ist umgesetzt:

| Bereich | Wo |
|---|---|
| Akku nach Update prüfen (Benachrichtigung + Dialog, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) | `widget/LiveExtras.kt` (`BatteryCheck`), `UpdateReceiver`, `MainActivity.onResume` |
| Widget: einzeilige Texte, Knöpfe in jeder Größe (schmal/breit/hoch), Test `WidgetSizesTest` | `res/layout/widget_scrobbles*.xml`, `WidgetUpdater.WIDGET_SIZES` |
| Beide Last.fm-Bildhosts, Rückfall bei 404/403/5xx/Verbindungsfehler | `AppContainer.kt` (`LastFmImageFallback`), Live-Test `bothImageHostsWork` |
| Scrobbeln standardmäßig aus (auch nach Login) | `MainViewModel.finishLogin` |
| Zeitraum „Dieser Monat“ (Vergleich: gleiche Tage im Vormonat), einmalig sichtbar gemacht | `Period.MONTH`, `StatsRepository.previousWindow`, `SettingsRepository.migrateVisiblePeriods` |
| Anleitung: Callback-URL leer lassen | `setup_guide_2` |
| Cover von iTunes / MusicBrainz (beide aus), Player-Cover aus der Medien-Sitzung | `CoverClients.kt`, `ArtworkRepository`, `SessionArt` |
| Last.fm-Song-Infos, wenn Deezer den Song nicht kennt | `LastFmClient.parseTrackInfo`, `NowPlaying.kt` |
| Spenden (Bitcoin/Lightning), Sperrbildschirm-Benachrichtigung, abschaltbare Karten/Funktionen | `ui/screens/Settings15.kt`, `NowPlayingNotifier`, `DashCard` |
| Zeitraumvergleich, Hörsessions, Genre-Entwicklung (+ Untergenres), Künstler-Genres | `InsightsRepository`, `ui/screens/Analyses15.kt` |
| Jahresrückblick: Aufsteiger, Wiederentdeckt, Genres/Quartale, neu vs. bekannt, Hörzeit aus Songlängen | `InsightsRepository.yearExtras`, `ReviewScreen` |
| Scrobble-Diagnose mit Status + Grund (Room-Tabelle `scrobble_log`) | `ScrobbleRepository.log`, `ui/screens/Diagnosis.kt` |
| Verlauf filtern (Datum, Künstler, Album, Häufigkeit) in der Suche | `RecentScreen` (`HistoryFilter`), `ScrobbleDao.filtered*` |
| Teilen-Karten (Künstler, Genres, Zeitraum, Vergleich, Kompatibilität) | `ui/screens/ShareCards.kt` |
| Sync/Datenqualität: wie weit die Historie reicht, Verlauf nur ab lückenloser Historie, Hinweise | `SyncStatus.syncedFromUts`, `StatsSnapshot.curveFromUts`, `CoverageNote` |
| Room v4: `track_length`, `scrobble_log` (Migration 3→4, `MigrationTest.v3ToV4KeepsEverything`); v5: Namen ohne Groß-/Kleinschreibung (Migration 4→5) | `data/local/Database.kt` |

### Nach Test-APK „1.5.0 komplett“ (Rückmeldung des Nutzers: „scheint sonst alles zu passen“)

| Problem | Ursache → Lösung | Wo |
|---|---|---|
| „Zuletzt“: keine Cover bei Songs, die es nur auf YouTube Music gibt („Läuft gerade“ hatte sie) | „Läuft gerade“ nutzt das Cover aus der Medien-Sitzung, „Zuletzt“ nur Last.fm/Deezer/iTunes/MB – die kennen solche Songs nicht → Player-Cover wird dauerhaft gespeichert (`filesDir/player_art`, 300 px, max. 4000, Schlüssel Song + Album, Original- und korrigierte Namen, folgt Last.fm-Korrekturen) und überall zuerst genutzt. Gilt für Songs, die **ab jetzt** mit Live-Modus laufen. | `data/PlayerArtStore.kt`, `ArtworkRepository.local`, `Artwork` in `Common.kt`, `MediaWatcherService` |
| Abend-Erinnerung / Wochenbericht kamen nicht | Periodische WorkManager-Jobs (24 h / 7 Tage) drifteten und wurden von Doze stundenlang verschoben; der Wochenbericht wertete montags die neue, leere Woche aus; die Erinnerung brauchte die komplette Historie → Wecker (`AlarmManager.setAndAllowWhileIdle`) um 20 Uhr bzw. Sonntag 18 Uhr startet einen einmaligen Job und stellt den nächsten Wecker; nach Neustart/Update/Zeitzonenwechsel neu gestellt (`RECEIVE_BOOT_COMPLETED`); Bericht immer über die Woche, die am Sonntag endete; Serie aus den lokalen Tagen; Knöpfe „Erinnerung/Wochenbericht testen“; Einträge im Protokoll („report“) | `data/ReportWorkers.kt` (`Reports`, `ReportAlarmReceiver`), `NotificationsCard` |
| Diagnose: „Player nicht erkannt“ fehlte | Freigegebener Player spielt ohne Titel/Künstler → Eintrag `NO_METADATA` (höchstens alle 30 min pro App) | `MediaWatcherService`, `LogReason.NO_METADATA` |
| Store-Bilder | neu erzeugt (10 Stück EN + DE), Bild 6 = Zeitraumvergleich, Bild 8 = Genre-Entwicklung | `ScreenshotTest.store*`, `fastlane/…/phoneScreenshots`, `assets/zapstore` |

### Nach Test-APK „Cover/Erinnerung“ (Rückmeldung: nur noch ein Fehler)

| Problem | Ursache → Lösung | Wo |
|---|---|---|
| Künstler doppelt gezählt („Maphra“ 5 + „MAPHRA“ 5 in der Blasen-Karte) | Eigene Scrobbles wurden in der Schreibweise des Players gespeichert, der Sync fügte Last.fms Schreibweise als **zweite Zeile** hinzu (Unique-Index unterschied Groß-/Kleinschreibung) → Room **v5**: `artist`/`album`/`track` mit `COLLATE NOCASE` (Gruppierung, Unique-Index, Suche ohne Groß-/Kleinschreibung), Migration 4→5 entfernt vorhandene Doppel (gleiche Sekunde, gleiche Namen ohne Groß-/Kleinschreibung, auch Umlaute; die spätere = synchronisierte Zeile bleibt, Cover wird übernommen); jede Sync-Seite gleicht ab und übernimmt Last.fms Schreibweise (`ScrobbleDedup.reconcile`) | `data/local/ScrobbleDedup.kt`, `Database.kt` (`MIGRATION_4_5`), `SyncEngine.store`, Tests `ScrobbleDedupTest`, `MigrationTest.v4ToV5RemovesCaseDuplicates` |

Rückmeldung zur Test-APK mit diesem Fix: „scheint alles zu funktionieren“. Einzelne Cover laden nicht (nur sehr wenige Songs, Nutzer vermutet einen nachvollziehbaren Grund) – bei Bedarf Song + Screenshot erfragen und im Protokoll nach „blocked host“/Ladefehlern schauen.

Hinweis für den Nutzer: Die Abend-Erinnerung meldet sich absichtlich **nur**, wenn heute noch nichts gehört wurde und eine Serie läuft.

### Nächste Schritte
1. Auf Rückmeldungen zu 1.5.0 warten. Einzelne fehlende Cover (sehr wenige Songs) ggf. mit Song-Namen + Screenshot untersuchen.
2. F-Droid-Antrag frühestens Ende Februar 2027 (Rezept dann auf 1.5.0 aktualisieren).

### Bauumgebung (Erkenntnisse 1.5)
- `fdroidserver` lässt sich mit dem System-Python nicht installieren (`install_layout`-Fehler bei `clint`/`args`) →
  eigenes venv: `python3 -m venv /opt/fdroid-venv && /opt/fdroid-venv/bin/pip install fdroidserver==2.4.6 apksigcopier`.
- GitHub-Releases anlegen ist für die Sitzung weiterhin gesperrt (403) → Nutzer legt das Release an (Text als Codeblock schicken,
  Dateien kann er am Handy schlecht kopieren). F-Droid-Quelle per PR auf `main` des fdroid-Repos, Nutzer merged.
- Maven Central drosselt stark (429). Hilfreich: `~/.gradle/gradle.properties` mit
  `systemProp.org.gradle.internal.repository.max.retries=25`, `systemProp.org.gradle.internal.repository.initial.backoff=6000`,
  `org.gradle.parallel=false` und Gradle in einer Schleife wiederholen.
- Die Robolectric-Laufzeit `org.robolectric:nativeruntime-dist-compat:1.0.20` (165 MB) kam nie durch. Sie wurde vom Google-Spiegel
  `maven-central.storage-download.googleapis.com` geladen (SHA-1 = Maven Central) und nach `~/.m2` gelegt. **Nur lokal** steht in
  `settings.gradle.kts` dafür `mavenLocal { content { includeModule(...) } }` (Kommentar „TEMP-LOCAL“) – **nie committen**,
  den Release aus einer frischen Kopie bauen.
- `itunes.apple.com` antwortet aus der Cloud-Umgebung mit 403 (vom Handy aus normal) – die Treffer-Logik ist mit Unit-Tests abgedeckt.

## Stand 1.4.1 (veröffentlicht)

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
