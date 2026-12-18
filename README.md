# Zamboni

Material 3 Android app (`io.rbware.zamboni`) built with Jetpack Compose, with adaptive layouts for phones, foldables and tablets.
Version 4.0.0. Scores for the NHL, AHL, ECHL, SPHL, FPHL, LNAH and NAHL, hockey news from several feeds, a Social feed of
Mastodon accounts and YouTube channels, game and news alerts, Live Updates and team radio for
your favorite teams.

## Features
- **Leagues**: follow only the leagues you care about (NHL by default), chosen in onboarding
  before favorite teams and changed any time in Settings. Turned-off leagues disappear from
  scores, teams, alerts and Live Updates; at least one stays on. They are listed by level:
  professional (NHL, AHL, ECHL, SPHL, FPHL), semi-professional (LNAH) and juniors (NAHL).
- **Scores**: games from every league you follow by day, with favorites first and league filters. Live game
  clocks count down every second between updates.
- **Game details**: scoring by period, team stats, and "Where to watch": national and local
  TV and streaming broadcasts, and each team's radio broadcast to listen to in the app.
- **Statistics**: tap a team in a game's details for its season (record, goals, power play) and
  sortable skater and goalie tables, or a scorer or assist for that player's season, recent
  games, past seasons and playoffs. How much there is depends on the league.
- **Team radio**: keeps playing in the background with the usual media controls in the
  notification and on the lock screen. A now-playing bar above the navigation pauses, resumes
  or stops it from any tab, and opens the game when tapped.
- **Alerts**: game start, goals, final score and breaking news for your favorite teams.
- **Live Updates** (Android 16+): while a favorite team plays, the score shows as a chip in the
  status bar and a pinned notification shows the score, period and clock, kept up to date
  every few seconds.
- **Mute this game**: in a favorite team's game details, for when you're watching anyway. No
  alerts and no Live Update for that one game; other games aren't affected.
- **News**: articles from the RSS feeds you choose.
- **Social**: posts from Mastodon accounts (including mirrors of team and media accounts) and
  videos from YouTube channels. Tap a team to turn on all of its accounts at once, in
  Settings, onboarding or the empty Social tab.

## Screenshots

### Phone

| Scores | Game details | News |
| :---: | :---: | :---: |
| <img src="docs/screenshots/phone_scores.png" width="240" alt="Scores list with final scores"> | <img src="docs/screenshots/phone_game.png" width="240" alt="Game details with scoring by period"> | <img src="docs/screenshots/phone_news.png" width="240" alt="News feed"> |

| Social | Settings | About |
| :---: | :---: | :---: |
| <img src="docs/screenshots/phone_social.png" width="240" alt="Social feed of Mastodon posts and YouTube videos"> | <img src="docs/screenshots/phone_settings.png" width="240" alt="Settings"> | <img src="docs/screenshots/phone_about.png" width="240" alt="About screen"> |

### Live games

| Mute this game | Where to watch and radio | Now-playing bar |
| :---: | :---: | :---: |
| <img src="docs/screenshots/phone_game_live.png" width="240" alt="Live game details with the Mute this game switch"> | <img src="docs/screenshots/phone_where_to_watch.png" width="240" alt="Where to watch: TV broadcasts and team radio, one stream playing"> | <img src="docs/screenshots/phone_now_playing.png" width="240" alt="Scores list with the now-playing bar for team radio"> |

<p align="center">
  <img src="docs/screenshots/phone_live_update.png" width="360" alt="Live Update: score chip in the status bar, radio player and the Live Update notification"><br>
  Live Update: the score chip in the status bar, the radio's media player and the Live Update
  notification.
</p>

### Foldable (unfolded)

On a wide screen the scores, news and social feeds fill the screen in two columns; opening a
game slides its details in beside the list (closed with the X or back). Settings show the
section being edited beside the list.

| Scores | Game details |
| :---: | :---: |
| <img src="docs/screenshots/foldable_scores.png" width="400" alt="Scores in two columns"> | <img src="docs/screenshots/foldable_game.png" width="400" alt="Scores with game details beside them"> |

| News | Social |
| :---: | :---: |
| <img src="docs/screenshots/foldable_news.png" width="400" alt="News in two columns"> | <img src="docs/screenshots/foldable_social.png" width="400" alt="Social feed in two columns"> |

| Settings: favorite teams | Settings: social accounts |
| :---: | :---: |
| <img src="docs/screenshots/foldable_settings.png" width="400" alt="Settings with favorite teams beside them"> | <img src="docs/screenshots/foldable_settings_social.png" width="400" alt="Settings with social accounts beside them"> |

| Live game: Mute this game | Where to watch and radio |
| :---: | :---: |
| <img src="docs/screenshots/foldable_game_live.png" width="400" alt="Live game details beside the scores, with the Mute this game switch"> | <img src="docs/screenshots/foldable_where_to_watch.png" width="400" alt="Where to watch beside the scores, with team radio playing"> |

| Now-playing bar |
| :---: |
| <img src="docs/screenshots/foldable_now_playing.png" width="400" alt="Scores in two columns with the now-playing bar for team radio"> |

## Stack
- Kotlin 2.3, AGP 8.13, Gradle 8.13, JDK 17 target
- Jetpack Compose (BOM 2026.06.01), Material 3 with dynamic color
- `material3-adaptive` (list/detail pane scaffold for Settings) and `material3-adaptive-navigation-suite`
- Media3 (ExoPlayer with HLS, MediaSession) for team radio
- minSdk 26, targetSdk / compileSdk 36

## Layout
```
app/src/main/java/io/rbware/zamboni/
|-- ZamboniApplication.kt        # creates the AppContainer, image loader, logo prefetch
|-- MainActivity.kt              # splash, then onboarding (first run) or main UI
|-- di/AppContainer.kt           # manual DI: HTTP client, APIs, repositories
|-- data/
|   |-- model/                   # Game, Team, NewsArticle, ...
|   |-- remote/                  # NHL, hockeynerd.com, HockeyTech and Gamesheet APIs (Retrofit) and response models
|   |-- scores/                  # schedule + game details repositories and mappers
|   |-- stats/                   # team and player statistics: repository interface, NHL source, every league's mapper
|   |-- news/                    # RSS sources, parser and repository
|   |-- social/                  # built-in accounts, Mastodon/ActivityPub and YouTube clients, feed
|   |-- logos/                   # NHL logo URLs and offline prefetch
|   |-- preferences/             # DataStore-backed user choices + migrations
|   `-- teams/                   # team lists for favorites (NHL placeholder data, others from their APIs)
|-- notifications/               # background checks for alerts, Live Updates service, game mutes
|-- radio/                       # team radio: playback service and the UI's player controls
`-- ui/
    |-- ZamboniApp.kt            # NavigationSuiteScaffold: bottom bar, rail or drawer by window size
    |-- NowPlayingBar.kt         # radio controls shown above the navigation while it plays
    |-- onboarding/              # first-run flow: welcome, teams, notifications, news, social
    |-- preferences/             # pickers shared by onboarding and Settings
    |-- scores/                  # Scores tab: date, filters, game list and game detail
    |-- stats/                   # team and player statistics, opened from a game's details
    |-- news/                    # News tab: articles from the chosen RSS sources
    |-- social/                  # Social tab: posts and videos from the chosen accounts
    |-- settings/                # Settings tab: onboarding choices, HockeyTech and Gamesheet keys, About
    `-- theme/                   # color scheme, typography, ZamboniTheme
```
Also: `docs/screenshots/` (README images).

## Adding a league
1. Add it to `Leagues.all` in `data/leagues/Leagues.kt`. The ID is saved in user preferences:
   keep it unique and never change it. It then appears in the league picker (onboarding and
   Settings), under its `LeagueCategory`, and the Scores filter. A new category is one more
   `LeagueCategory` entry with a string for its heading.
2. Write a `ScoresRepository` for it (and a `TeamRepository` for its favorites list), with
   game and team IDs that start with the league ID and a dash (e.g. `ahl-1029321`, `ahl-bel`).
3. Register it in `AppContainer`: a `MultiLeagueScoresRepository.Source` with the league's ID,
   and its team repository in `CombinedTeamRepository`. A league that's turned off is never
   loaded, so it costs nothing until someone turns it on.
4. For statistics, implement `StatsRepository` (usually on the same class) and add it to
   `AppContainer.statsRepository`. Leave out stats the source doesn't have; throw
   `StatsNotAvailableException` for a team or player it doesn't know.
5. If its source needs a key, follow the HockeyTech or Gamesheet pattern (`ApiKeyProvider`,
   `ApiKeySection`) and show the Settings entry only while the league is on.

A league on HockeyTech's feed needs no new repository: add a `HockeyTechLeague` (client code,
the public key from the league's website, record format), then a `HockeyTechRepository`, key
provider and Settings entry for it, as for the AHL, ECHL and SPHL. A league whose website runs on
DigitalShift (HockeyShift) needs only a `DigitalShiftLeague` and a `DigitalShiftRepository`.

## Adding a news source
Add one line to `data/news/NewsSources.kt`:
```kotlin
NewsSource(id = "example", name = "Example Hockey", feedUrl = "https://example.com/feed/"),
```
- `id` is saved in user preferences: keep it unique and never change it after release.
- The feed must be RSS 2.0 served over https.
- It then appears in onboarding and Settings automatically.

## Scores data
Scores and game details come from the public NHL web API (`api-web.nhle.com`, no key
needed). If a request to it fails, the same request is retried against hockeynerd.com
(`FallbackScoresRepository`). Both use the NHL's game IDs, so a game listed by one source can
be opened through the other. Season records come from the NHL standings, and team colors
(which the NHL API doesn't provide) are a fixed table in `NhlTeamColors`.

NAHL scores and teams come from the Gamesheet stats gateway (`gateway.gamesheet.io`), which
needs a partner API key. No key ships with the app: users enter their own under
Settings > NAHL data (Gamesheet). The key is checked against Gamesheet before it is saved and
is stored on the device only. Without a key the NAHL is left out (no games, teams or filter).

AHL, ECHL and SPHL scores, game details and teams come from HockeyTech's LeagueStat feed
(`lscluster.hockeytech.com`), the data behind theahl.com, echl.com and thesphl.com. Each league needs its
own key; the app uses the public one that the league's website sends (`HockeyTechLeague`).
Users can enter another under Settings > AHL data, ECHL data or SPHL data (HockeyTech), which is
checked the same way as a Gamesheet key.

FPHL scores, game details and teams come from DigitalShift (`web.api.digitalshift.ca`), the data
behind federalhockey.com. There is no key: like any visitor's browser, the app asks for a ticket
with the website's public ID (`DigitalShiftLeague`).

LNAH scores and teams come from the schedule page of lnah.com, which has no API but carries the
season's games as JSON.

### Statistics
| League | Team | Players |
| --- | --- | --- |
| NHL | standings, `club-stats` | `player/{id}/landing`: season, last 5 games, NHL career |
| AHL, ECHL, SPHL | `statviewfeed` `teams` (also with `special=true`) and `players` | `statviewfeed` `player` |
| FPHL | tables on the `standings/table` and `team/stats` pages | tables on the `player` page |
| NAHL | `stats/standings`, `stats/players`, `stats/goalies` | the same, this season only |
| LNAH | counted from the season's results | none |

- The NHL API used has no power play or penalty kill rates.
- SPHL tables have no wins column and count extra-time results together; wins are worked out
  from games played, and the last 10 games are put in the same order as the record.
- HockeyTech's team lists give a traded player's whole season, not just their games for that
  team; it has no list split by team. The player's own page does split it.
- FPHL tables are read by column heading. A traded player's main row has the whole season, so a
  team's list uses the row below it for that team.
- Goals in live NAHL games only name the scorer, who is then looked up by name on the team.
- LNAH player pages are off limits to automated clients (robots.txt). Its points are left out, as
  they can't be told from the results alone.

Notes on the HockeyTech data:
- Days around today (one game day either way) come from the `scorebar` view, which is small
  and has live status. Other days come from the season's full `schedule`, which is about 2 MB
  (150 KB gzipped), so it is kept for 30 minutes.
- Game details come from `statviewfeed` `gameSummary` (goals with assists, strengths and season
  totals, shots, power plays, penalty minutes), with the period and clock from the `gc` feed's
  `clock` tab.
- A wrong key gets HTTP 200 with the text "Invalid key.", and `gameSummary` is wrapped in
  parentheses, so responses are parsed by hand (`decodeHockeyTech`).
- Team IDs are the league ID plus HockeyTech's team code (e.g. `ahl-bel`, `sphl-fay`), and
  game IDs the league ID plus HockeyTech's game ID. Version 1.0 had a placeholder AHL list with
  a few different codes; `AhlTeamIdMigration` renames those favorites.
- Logo files are named by team ID but sometimes carry a season (`373_94.png`) or are JPEGs, so
  the URLs from the team list are used rather than built.
- Records are W-L-OTL-SOL for the AHL and ECHL, and W-L-OTL for the SPHL.
- Faceoffs and hits aren't recorded in every rink, so they are left out when both read 0.

Notes on the DigitalShift data (FPHL):
- Responses are parts of web pages. The schedule has its games as JSON; goals are read from the
  table on the game's summary page, and the live period and clock from its header. If those
  pages change, games still show with their scores, shots and penalty minutes.
- The whole season (about 480 games, 90 KB gzipped) is kept for 30 minutes. Days around today
  are fetched fresh, as just those games.
- Records are counted from the season's results, as W-L-OTL.
- Seasons have no dates, so the one for a day is picked by the years in its name.
- Team IDs use the team's code (e.g. `fphl-bbb`), since the numeric ones change every season.
  Game IDs include the season, which is needed to look a game up.

Notes on the LNAH data:
- The page has the whole season, about 40 KB gzipped. It is reloaded at most every 50 seconds
  for days around today, and every 30 minutes otherwise. Only the current season is available.
- There are no goals, team stats or clock, only the score, and the period if the site gives it.
  Goals are on the game summary pages, which the site's robots.txt asks automated clients not
  to fetch.
- The site doesn't tell cancelled games from postponed ones; both show as postponed.
- Logos come from the page's scoreboard, which only has teams playing around now. Others show
  their abbreviation until one turns up.
- Team IDs are the site's numbers (e.g. `lnah-92931`), which stay the same between seasons.

Notes on the Gamesheet data:
- Games, scores, goal scorers and team stats come from `stats/unifiedschedule` (the data
  behind the nahl.com game center), one request per season for a day, or per game for details.
- Seasons are looked up through one club's `myclub` page (Lone Star Brahmas, `4-605`).
  Regular season, exhibition and playoff seasons overlap, so a day may query several.
- Goal times are given as time left on the clock; they are converted to time elapsed assuming
  20-minute periods and 5-minute overtime.
- No assists, goal strengths or player photos are available.
- Live games show as "In progress": scores seem to be entered only after the game, so a live
  score is only shown if one has been entered.
- Team IDs are built from team names (e.g. `nahl-lone-star-brahmas`), since Gamesheet's
  numeric team IDs change every season. A renamed team would need a favorites migration.

## Live games
- **Freshness**: the NHL API sits behind a CDN that caches scores for about 20 seconds and a
  game's details for about 10. The app reads the `Age` and `Cache-Control` headers to time each
  refresh just after a fresh copy appears, and to know how old the clock it shows is.
- **Ticking clock**: between updates the clock counts down on screen from that moment. It
  stops 30 seconds after the last update, and corrects itself (e.g. after a whistle) on the
  next one. The scores list takes newer data from an open game's details, so both agree.
- **Live Updates**: a foreground service (`LiveGameService`, type `specialUse`) runs while a
  favorite team's game is on and stops when none is. It refreshes the notification, and runs
  the regular alert check every 20 seconds so goal alerts keep pace. Android only lets it start
  while the app is on screen or from an exact alarm, so it starts when the app is opened, or at
  puck drop if "Alarms & reminders" is allowed (Settings > Notifications links to it).
  Otherwise the regular background checks show the Live Update and refresh it every couple of
  minutes.
- **Broadcasts and radio**: both come from the game's `landing` data (`tvBroadcasts` and each
  team's `radioLink`, an HLS stream). Network codes are expanded in `BroadcastNames`; unknown
  codes are shown as they are. Not every team has a radio stream for every game. AHL, ECHL and SPHL
  teams link to their broadcaster's web page instead (iHeartRadio, Mixlr...), which opens in the
  browser.

## Build
```sh
./gradlew assembleDebug        # debug build installs as io.rbware.zamboni.debug
./gradlew testDebugUnitTest
```

## Verifying a release
APKs in the releases tab are signed with the actual RBWare key. YOU SHOULD NOT TRUST THIS AND SIGN IT YOURSELF. As of right now, the SHA only exists here and my website is displaying github pages so I do not really have a good solution at the moment. I will update this at some point in the future. The SHA-256 fingerprint of the signing certificate is:

```
io.rbware.zamboni
BB:8A:51:22:AF:65:45:D3:58:D8:08:0E:EF:F7:E3:31:7D:8B:24:EC:25:6B:9A:15:4F:A6:BF:22:23:CB:91:C3
```

Check a downloaded APK with `apksigner` (Android SDK build-tools):

```sh
apksigner verify --print-certs app-release.apk
```

The "certificate SHA-256 digest" line should read
`bb8a5122af6545d358d8080eeff7e3317d8b24ec256b9a154fa6bf2223cb91c3`. Apps such as AppVerifier can check an installed copy against the
fingerprint above.
