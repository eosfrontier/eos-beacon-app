# Beacon phone app — notes

_To understand this, start with `README.md`, then read `AlertDispatcher.kt`, `BeaconService.kt` and `BeaconApi.kt` in
`app/src/main/java/nl/eosfrontier/beacon/`, then the plan at `../BEACON_PHONE_APP_PLAN.md` (Phase 2).
For the lock screen (Phase 4) read `Standby.kt` and `BeaconWallpaper.kt` next; for the speaker
button, `SoundMode.kt`; for the "new version" banner, `UpdateCheck.kt`; for the alert screen,
`AlertActivity.kt` and `AlertScreenCheck.kt`; for "Beacon changed", `BeaconCheck.kt` and eos-beacon's
`test/companion-app.test.js`; for releases, "Releasing" below and `.github/workflows/release.yml`; for dependency updates,
"Dependabot" below._

## Dependabot (2026-12-15)

`.github/dependabot.yml` has Dependabot open pull requests for newer versions:

- **Gradle**, weekly on Mondays: the libraries and plugins in `gradle/libs.versions.toml` and the
  Gradle wrapper. AndroidX and Compose come as one pull request; the Android Gradle plugin and Kotlin's
  Compose plugin as another; OkHttp, JUnit and org.json each get their own. At most 5 open at once.
- **GitHub Actions**, monthly, all in one pull request: the actions in both workflows.
- A new version waits 7 days before it's offered (`cooldown`), so a broken or hijacked release has
  time to be pulled first.

Handling them:

- Each one runs the Build check (build, lint, unit tests). Dependabot's pull requests get no secrets;
  the Build check needs none, and the release workflow only runs on tags.
- Actions and test-only updates (JUnit, org.json): merge when Build passes.
- Anything that ends up in the app (AndroidX, Compose, OkHttp, the Android Gradle plugin, Kotlin):
  merge when Build passes. It reaches players with the next release, whose draft gets the usual phone
  check (alerts, sound, lock screen, Play Protect).
- An Android Gradle plugin update may need a newer Gradle or compileSdk; Build shows it, and that
  follow-up is done by hand.
- `targetSdk` isn't a dependency: it stays at 36 on purpose (see `app/build.gradle.kts`).
- Checked: the file passes SchemaStore's `dependabot-2.0` schema, which also rejects a misspelt key.
  Whether Dependabot reads the version catalog as intended shows in its first pull requests.

Dependabot **alerts** and **security updates** aren't in the file: they are repo settings (Settings →
Advanced Security), turned on 2026-12-15. They work from GitHub's dependency graph, which on its own
only saw the four GitHub Actions: it can't read `libs.versions.toml`. So
`.github/workflows/dependency-graph.yml` (Gradle's `dependency-submission` action) resolves the build
on every push to `main` and submits every library the app uses, transitive ones included. On a pull
request that changes the build it only checks that the graph can be made, without write access, so
Dependabot's own pull requests can run it too. Weekly version updates don't need any of this:
Dependabot reads the catalog itself.

Only the runtime classpaths count (`dependency-graph-include-configurations: '.*RuntimeClasspath'`):
what goes into the APK, plus the unit tests'. The first full submission (2026-12-15, 272 libraries)
raised 8 alerts, all in the Android Gradle plugin's own classpath (`gradlew buildEnvironment`):
Guava, Bouncy Castle (`bcprov`, `bcpkix`), jose4j, jdom2, commons-lang3 and httpclient. None of them
are in the release, debug or unit-test classpaths, so none reach a phone. Dependabot's security
updates for them all failed: only a newer Android Gradle plugin changes them, and the weekly updates
already offer that. Limiting the graph closes those alerts and keeps every new one about the app.

## Release signing and the release workflow (2026-12-15)

Releases are signed with the club's release key and built by GitHub, never on someone's PC. The key
lives only in 1Password and in the repo's secrets; `app/build.gradle.kts` reads it from environment
variables (`BEACON_KEYSTORE_FILE`, `BEACON_KEYSTORE_PASSWORD`, optional `BEACON_KEY_ALIAS`, default
`beacon`, and `BEACON_KEY_PASSWORD`, default the store password). Without them a release build comes
out unsigned, so the normal build and CI don't need the key.

### Releasing

Once, by the maintainer (Claude never makes or sees the key):

1. Make the key (PKCS12, RSA 4096, about 27 years; the name is the club's, it's readable in every APK):
   `keytool -genkeypair -v -keystore "$HOME\beacon-signing\beacon-release.jks" -storetype PKCS12
   -alias beacon -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Beacon app, O=Eos Frontier, C=NL"`
   (keytool is in Android Studio's `jbr\bin`). Keep the folder outside every repo.
2. Put the `.jks` file and its password in 1Password. Lost key: no update ever installs over the app
   again. Leaked key: anyone can make an "update" that does.
3. Repo secrets `BEACON_KEYSTORE_BASE64` (the file in base64) and `BEACON_KEYSTORE_PASSWORD`; repo
   variable `BEACON_CERT_SHA256` (keytool `-list -v`'s `SHA256:` line), so no other key can sign a
   release. Optionally move the secrets into the `release` environment and add a required reviewer:
   then every release run waits for an approval.

Each release:

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`, add a section here, merge to `main`.
2. Tag that commit and push the tag: `git tag -a v0.2.8 -m "Beacon 0.2.8"` then
   `git push origin v0.2.8`. The tag must be `v` + `versionName` (the workflow checks); a tag with a
   `-` (`v0.3.0-beta1`) makes a pre-release, which the app's "new version" bar ignores. **Only ever
   release by pushing a tag**, never with GitHub's "Draft a new release" button (see Gotchas).
3. `.github/workflows/release.yml` builds and tests it without any cache, signs it, checks the
   certificate, and makes a **draft** release with `beacon-0.2.8.apk`, its SHA-256 and the
   certificate's, plus notes generated from the commits. About 4 minutes.
4. Install the draft's APK on a phone from My Files (so Play Protect scans it) and check it (Setup
   all ✔, a test alert, connected). Then open the draft on the Releases page, Edit, keep "Set as the
   latest release" ticked, and Publish. Phones show the "new version" bar within 12 hours.

### Status

- **First release: 0.2.7, published 2026-12-15 21:13**
  (https://github.com/eosfrontier/eos-beacon-app/releases/tag/v0.2.7). Merged as #1 (`df26af0`);
  tag `v0.2.7` on that commit. The release run passed every step in about 4 minutes and signed with
  the club's key: `CN=Beacon app, O=Eos Frontier, C=NL`, SHA-256
  `F5:53:E4:93:93:81:8A:87:DD:56:5A:28:FB:55:B6:DA:B8:4E:CB:F9:FA:17:B3:29:F0:0C:B7:F5:C0:6A:23:75`
  (also in the README and the repo variable `BEACON_CERT_SHA256`).
- **On the phone (S24 FE) 2026-12-15 21:10**: the debug 0.2.6 uninstalled, the draft's APK installed
  from My Files. Play Protect allowed it (verdict 0 at every check), logcat showed no crash or ANR,
  and everything worked (Setup, test alert, broadcasts). So the R8 build runs fine on a device.
- GitHub made the `release` environment at the first run, without protection rules; the secrets are
  repo secrets.
- Tested locally with Android's own debug key (no new key made): without the variables
  `assembleRelease` gives `app-release-unsigned.apk` (1.6 MB); with them a signed `app-release.apk`
  (0.2.7, versionCode 12) whose certificate is the debug key's, as `apksigner` and keytool agree.
- The workflow's own shell steps ran locally with GitHub's environment simulated and a stub for `gh`:
  a normal run makes the draft with the right notes; a wrong tag, a missing secret and a wrong
  certificate each stop it with a clear error; the key file is removed every time.

### Gotchas

- AGP 9 only has unit tests for the debug build: `testReleaseUnitTest` doesn't exist, so the workflow
  runs `testDebugUnitTest` (plain Kotlin, the same code).
- `apksigner` prints `V2 Signer: certificate SHA-256 digest: …` for this app (minSdk 26, so no v1
  signature), not `Signer #1 certificate …`; the workflow reads both.
- keytool shows the fingerprint as `4A:74:…`, apksigner as `4a74…`; the check ignores colons and case.
- Installs made before the first release are debug-signed: Android won't update them with a release.
  Uninstall them once (the release notes say so).
- Draft releases don't count as "latest" in GitHub's API, so the app ignores them until published.
- **A draft is easy to miss**: only maintainers see it, at the top of the Releases page; the repo's
  front page still says "No releases published", and its address is `…/releases/tag/untagged-…`
  until it's published.
- **Never make a release by hand.** The first time, a release made with GitHub's button before the
  workflow was merged created tag `v0.2.7` on the wrong commit (`df8ff33`, no workflow) and a
  published, empty release. A release with that tag then blocks the workflow's draft. Fix: delete
  that release and its tag (`gh release delete v0.2.7 --cleanup-tag`), then tag the right commit
  and push the tag again.
- A release build isn't debuggable: `run-as` can't read its log. Use Setup's "Share the log", or
  `adb logcat` (Play Protect's verdict is in the `Finsky … VerifyApps` lines).

| File | What |
|---|---|
| `app/build.gradle.kts` | release `signingConfig` from the environment |
| `.github/workflows/release.yml` (new) | tag → tested, signed, checked APK in a draft release |
| `README.md` | where the release steps are |
| `.gitignore` | `*.apk`, `*.aab` |

## 0.2.7: the repo (2026-12-15)

The app has a home: https://github.com/eosfrontier/eos-beacon-app, public, in the eosfrontier
organisation (created 2026-12-15, default branch `main`). First pushed 2026-12-15.

- **"New version" check on.** `UPDATE_CHECK_URL` is
  `https://api.github.com/repos/eosfrontier/eos-beacon-app/releases/latest`. Until the first release
  GitHub answers 404 (checked 2026-12-15), which counts as "nothing newer", so no banner. Tag releases
  `v0.2.7` and so on. A Play Protect scan of a build with the check on is still due (new network
  traffic, see 0.2.4).
- **`README.md`** (new): what the app does, installing from Releases, what it connects to, how it
  keeps up with Beacon, how to build. For players and club maintainers; this file stays the dev log.
- **CI** (`.github/workflows/build.yml`, new): every push to `main` and every pull request builds,
  lints and runs the unit tests on Ubuntu with Temurin 25 (Android Studio's JBR here is 25 too). The
  tests against a real Beacon skip themselves; the reports are kept as an artifact. It first runs on
  the first push.
- **Beacon's test names the repo**: "Be aware: this change breaks the Beacon phone app
  (https://github.com/eosfrontier/eos-beacon-app): …", and its README and workflow say
  `eos-beacon-app` (still the uncommitted branch `test/companion-app-contract`).
- **Checked before publishing.** `.gitignore` keeps out keystores, `local.properties`, `dist/` (the
  friend package) and build output. No codes or keys in any file. The fonts, `level_change.ogg`
  (Beacon's `loghide.ogg`) and `fallback_alert.ogg` (Beacon's `emergency_radio.ogg`) are byte for byte
  files that are already public in eos-beacon. beacon-test's address is already public in
  Gemberkoekje/gembernodes. Neither repo has a licence: that's the club's call.
- **Built**: lint 0 findings, 46 unit tests pass (4 skipped without local Beacons), APK 0.2.7
  (versionCode 12). Not installed on the phone.

### Gotchas

- `gradlew` must be executable in git (`git add --chmod=+x gradlew`), or CI fails with "Permission
  denied": Windows doesn't keep the bit.
- Still no release signing. GitHub Releases needs the release key first (made with keytool by the
  maintainer, never by Claude), and a release workflow needs it and its passwords as repo secrets.
  The debug builds installed so far can't update to a release-signed build: uninstall them first.

| File | What |
|---|---|
| `README.md` (new) | the repo's front page |
| `.github/workflows/build.yml` (new) | build, lint and unit tests on GitHub |
| `app/build.gradle.kts` | `UPDATE_CHECK_URL`, 0.2.7 (versionCode 12) |
| `UpdateCheck.kt` | KDoc names the repo |

## 0.2.6: "Beacon changed" (2026-12-15)

The app has its own copy of Beacon's event names, fields and values. Before, when Beacon changed one,
the app carried on with defaults and said nothing: a renamed `broadcastReceive` meant no alerts at all
while it showed "online", and a missing priority turned every alert into a quiet reminder. Now
`BeaconCheck` compares what arrives with what the app understands. A mismatch shows as a red
"BEACON CHANGED" bar under the IC date on the home screen (no ✕: it goes once Beacon's data matches
again) and "Beacon changed: update the app" in the status notification, with the reason in the log
(`[check]`). Mock approved in the chat before building.

| Check (slot) | Catches |
|---|---|
| Within 10 s of connecting: `updateDynamicData` and `startConfig` (ANSWER) | events renamed: the level freezes, no catch-up |
| `startConfig` has 6 values, ICDateEnabled true/false, yearOffset a number (START) | its order changed |
| `updateDynamicData` has alertLevel, lastBC, portalStatus, orbStatus, countClients (STATE) | fields renamed |
| portal and canopy codes are the admin panel's (STATUS) | a new status shown as "Operational" |
| every `broadcastReceive` has a title, a page and a priority, a whole number from 1 (BROADCAST) | everything a quiet reminder |
| any socket event outside Beacon's ten (EVENT) | a renamed `broadcastReceive` |
| the broadcast list has `bcdefault` and an All clear (99), and sane priorities (CATALOGUE) | standby or All clear changed |
| `lastBC` is in the broadcast list (PAGE) | pages renamed or moved |

- A broadcast without a readable priority alerts as a heads-up (priority 3) instead of Beacon's
  default 1, a quiet reminder.
- Each slot clears when its next data looks right; an unknown event clears on the next connect;
  everything clears when the Beacon address changes. Alerts keep working as well as they can.
- **Beacon's side:** eos-beacon gets the same list as tests, so a maintainer sees "Be aware: this
  change breaks the Beacon phone app (eos-beacon-app's address): … Change the app as well, then update this
  test." Branch `test/companion-app-contract` on top of #38 (it needs `/api/broadcasts` and the
  server-side sound), worktree `C:\git\eosfrontier\eos-beacon-companion-test`, not committed yet:
  `test/companion-app.test.js` (11 tests: starts its own Beacon with test settings, connects as the
  app does, sends a broadcast, All clear and a force reset, downloads every page and sound, and checks
  the events in `index.js` and the admin panel's statuses), `test/companion-app/` (test settings and
  the preload that swaps them in), `npm test`, a GitHub Actions workflow
  (`.github/workflows/companion-app.yml`, every pull request) and a README section. Keep `APP` in
  that test, `BeaconCheck`'s lists and `Schemes.of` in step.

Gotchas:
- Priorities aren't just 1–10: Beacon also uses 88 (System Diagnostics) and 100 (ADMIN.OVERRIDE). The
  first draft would have shown "Beacon changed" for those; the Beacon test caught it on its first run.
  The rule is: whole numbers from 1, higher beats lower, 99 is All clear.
- Beacon answers unknown paths with its 404 page and status 200: the Beacon test compares page bodies
  with that page, and sounds by content type.
- eos-beacon's checkout uses `core.autocrlf=true`: its files are CRLF in the working tree.
- In Git Bash with `MSYS_NO_PATHCONV=1`, give `adb install` a `C:/…` path: `/c/…` isn't converted.
- The Beacon test needs Node 22 or later (built-in WebSocket and test runner); CI uses Node 24.

Status: built (lint 0 findings, 46 unit tests, 8 of them `BeaconCheckTest`). `BeaconApiTest` ran
against two local Beacons, with and without #38 (no tests skipped), and both broadcast lists pass the
check. Beacon tests: 11 of 11 pass, and three deliberate breaks (`broadcastReceive` renamed, `lastBC`
renamed, a new portal status in the admin panel) each failed with the "Be aware" message. On the phone
since 2026-12-15 16:57:27: connected to beacon-test, no `[check]` lines after the 10 s, and the status
notification reads "Online since 16:57". Not seen on the phone yet: the banner itself, which needs a
Beacon that sends something new.

App tests against local Beacons (PowerShell, from this folder; the preload keeps the real config.js
out of it):

```
$hook = "C:\git\eosfrontier\eos-beacon-companion-test\test\companion-app\use-test-config.js"
$env:PORT = "5098"; $a = Start-Process node -ArgumentList "-r", "`"$hook`"", "index.js" -WorkingDirectory "C:\git\eosfrontier\eos-beacon-companion-test" -WindowStyle Hidden -PassThru
$env:PORT = "5099"; $b = Start-Process node -ArgumentList "-r", "`"$hook`"", "index.js" -WorkingDirectory "C:\git\eosfrontier\eos-beacon" -WindowStyle Hidden -PassThru
Remove-Item Env:PORT
.\gradlew.bat testDebugUnitTest "-PbeaconTestUrl=http://localhost:5098" "-PbeaconLegacyUrl=http://localhost:5099"
Stop-Process -Id $a.Id, $b.Id -Force
```

| File | What |
|---|---|
| `BeaconCheck.kt` (new) | the checks, their slots, and what they show |
| `BeaconCheckTest.kt` (new) | what Beacon sends today passes; each kind of change is caught |
| `BeaconService.kt` | hands connects, events, state, start settings and the broadcast list to `BeaconCheck` |
| `BeaconApi.kt` | `catalogueProblem`, `cachedCatalogue` |
| `BeaconState.kt` | `beaconProblems` |
| `HomeScreen.kt` | `BeaconChangedBanner` |
| `Notifications.kt` | "Beacon changed: update the app" in the status line |
| `AlertDispatcher.kt` | forgets the problems when the address changes |
| `BeaconApiTest.kt` | a real Beacon's list must not look changed |
| `app/build.gradle.kts` | 0.2.6 (versionCode 11) |

## 0.2.5: alert screen fixes (2026-12-15)

Found while taking the Discord screenshots: Bomb Alert came in while Enemy Contact was still active,
and the screen stayed off. Two causes:

- **Home left the alert screen open.** The player had left Enemy Contact's alert screen with Home
  instead of Dismiss. Android keeps it, out of sight, behind the lock screen or the next app.
  `AlertActivity.isOpen` stayed true, so the standby screen kept away ("a full-screen alert is on
  top") and the player saw the bare lock screen. Now Home closes it (`onUserLeaveHint`, as on the
  standby screen). The alert stays on the home screen, the widget and the notification until All
  clear, and the sound isn't stopped.
- **An alert just after the power button.** Bomb Alert arrived 0.25 s after the power button was
  pressed on the unlocked phone. Android (SystemUI) still counted the phone as in use, so it showed a
  heads-up notification instead of the alert screen: the sound played, the screen stayed off. The
  system log has no launch for it at all (no `wm_create_activity` or `wm_new_intent`). The same alert
  sent again a few seconds later, with the screen properly off, opened normally.
  Now `AlertScreenCheck` looks 3 s after every full-screen alert. If the screen was off when it came
  in (`PowerManager.isInteractive`, false from the moment the power button is pressed) and no alert
  screen came to the front since (`AlertActivity.shownAt`, set in `onResume`), it opens a fresh one
  itself (`FLAG_ACTIVITY_CLEAR_TASK`), which turns the screen on. "Display over other apps" allows
  that from the background, as for the standby screen.
- It leaves alone: a phone that was in use as the alert came in (Android's heads-up is on purpose,
  also when the player then turns the screen off), a newer alert, All clear, an unlocked phone, and
  a phone without notifications or "Alerts over the lock screen" (the player turned those off).
  Without "Display over other apps" it only logs. If the alert screen still isn't showing 2 s after
  opening it, the log says so ("Android blocked it or the screen stayed off").
- `AlertActivity.isOpen` now counts alert screens: a fresh one can be created before the old one is
  destroyed.

Gotchas:
- The power-button case can't be reproduced on demand: it needs an alert within about a second of
  turning off an unlocked phone. `AlertScreenCheckTest` covers the decision.
- `AlertActivity.kt` and `AlertDispatcher.kt` have CRLF line endings, the other `.kt` files LF. Git
  Bash's `grep -c $'\r$'` reports every line as CRLF; count the bytes with Python instead.

Status: built (lint 0 findings, 38 unit tests, 5 of them `AlertScreenCheckTest`). On the phone since
2026-12-15 12:06:20: reconnected in 2 s (`MY_PACKAGE_REPLACED` arrived this time), and the
still-active Bomb Alert wasn't raised again. Not yet tested on the phone: adb can't open the alert
screen (`am start` gets "Permission Denial … not exported" for the shell), so a test needs the app's
own Test alert. With the speaker on Off it's silent; Test alert waits 5 s, and pressing the power
button just before it fires gives the power-button case.

| File | What |
|---|---|
| `AlertScreenCheck.kt` (new) | `AlertScreenDecision`, `AlertScreenCheck` (decide, schedule, open) |
| `AlertActivity.kt` | Home closes it; `shownAt`; `isOpen` counts alert screens |
| `AlertDispatcher.kt` | Schedules the check after each full-screen alert (also the test alert) |
| `app/build.gradle.kts` | 0.2.5 (versionCode 10) |
| `app/src/test/…/AlertScreenCheckTest.kt` (new) | When the check opens the alert screen, and when not |

## 0.2.4: "new version" banner (2026-12-15)

For installs from a GitHub download, which don't update by themselves. `UpdateCheck` asks GitHub's
latest-release API (`BuildConfig.UPDATE_CHECK_URL`), at most every 12 hours: when the home screen
opens and on the service's hourly heartbeat. A release newer than the installed version shows a bar
under the IC date (`UpdateBanner`, in the screen's title colour, the sound bar's shape): "NEW VERSION
x.y.z", a tap opens the release page, ✕ hides it until the next version.

- **On since 0.2.7**: `UPDATE_CHECK_URL` in `app/build.gradle.kts` points at
  eosfrontier/eos-beacon-app. Empty turns the check off, and then nothing goes over the network.
- Version tags are `v0.2.5` (a leading `v` and a suffix like `-scantest` don't count). Drafts and
  pre-releases are ignored, and a repo without releases (404) counts as "nothing newer".
- It opens the release page; it doesn't download or install anything itself (that would need the
  `REQUEST_INSTALL_PACKAGES` permission and looks like a dropper to Play Protect).
- GitHub allows 60 of these requests an hour per address. At an event with many phones behind one
  Wi-Fi some checks may fail; each phone tries again 12 hours later. If that becomes a problem, a
  small version file on Beacon's own server would do instead.
- For Play's Data safety form and a privacy policy: the check sends GitHub the usual request data
  (address, app's HTTP client), nothing about the player.
- A Play Protect check is due once it's on (new network code).
- Built (lint 0 findings, 33 unit tests, 4 of them `UpdateCheckTest`). Look approved from
  `beacon-phone-mock/update.html`. On the phone since 2026-12-15 11:45: reconnected at once, and
  with the check off no `update_*` setting was written and nothing went to GitHub.

| File | What |
|---|---|
| `UpdateCheck.kt` (new) | `Release`, `UpdateCheck` (check, compare, parse, dismiss), `UpdateBanner` |
| `Prefs.kt`, `BeaconState.kt`, `BeaconApp.kt` | The last check, the latest release, the dismissed version; restored at start |
| `BeaconService.kt`, `HomeScreen.kt` | Check on the heartbeat and when the home screen opens; the banner |
| `app/build.gradle.kts` | `UPDATE_CHECK_URL` (empty), 0.2.4 (versionCode 9) |
| `app/src/test/…/UpdateCheckTest.kt` (new) | Version order, GitHub's answer, when the banner shows |

## 0.2.3: alert level spelling (2026-12-15)

A beacon-test restart (after an admin code change) came back with "Code green - All clear" where the
admin panel had set "Code Green - All clear". The app compared the text exactly, so the phone chimed,
posted an "Alert level" notification and buzzed the band for no change. Now `AlertLevel.sameLevel`
ignores capitals and spaces: the new spelling is shown, logged as "same alert level, written
differently", without sound or notification (`AlertDispatcher.onAlertLevel`, test in `ModelTest`).
Built (lint 0 findings, 29 unit tests); on the phone since 11:34. That update's broadcast did
arrive, and the 0.2.2 start check then left the running connection alone (no double start).

## Sound modes (0.2.2, 2026-12-15)

A speaker button in the home screen's top bar (mock: `beacon-phone-mock/mute.html`, which shows a
simple on/off; the user then asked for three modes) opens a menu: **Sound and vibration** (the
default), **Vibration only**, **Off: no sound, no vibration**. For missions, outside the bastion, or
a work meeting while someone else tests Beacon. It stays as set, also after a restart.

### Status

- **On the phone since 2026-12-15 10:50** (lint 0 findings, 28 unit tests, 4 of them
  `SoundModeTest`). The channels exist as intended: `alerts_still` and `level_still` with
  vibration off, `alerts` and `level` still vibrating.
- **Play Protect: `SAFE`** for 0.2.2 (`scantest` build, installed from My Files, cloud scan
  2026-12-15 11:08). The new wording in the code ("SOUNDS OFF", "this alert was silent") is fine.
- **0.2.2 also fixes the reconnect after an update**: `BeaconApp` starts the connection 5 s after
  any start of the app if nothing else did (see Phase 2 Gotchas). On the 0.2.2 install the update
  broadcast was lost again, and the log shows `connection not running: starting it` at 10:50:57,
  connected the same second, without opening the app.
- Not on the phone: whether the band still buzzes for alerts on the still channels (it should:
  Gadgetbridge forwards by app, and the channels are high importance), and the look of the button,
  menu and icons (drawn on a Canvas, not checked in a mock).

### Decisions

- **Every mode still shows the alerts** (full screen, notification, band). The user offered "off
  sends no notifications at all" as a fallback if the channels got complicated; they didn't.
- **Vibration only** just skips `AlertSound`: the alerts and alert-level channels already vibrate.
- **Off** posts alerts and alert-level changes to two extra channels, `alerts_still` and
  `level_still`, without vibration: a channel's vibration is fixed once it exists. Reminders never
  vibrated, so they keep their channel. The still channels show in Android's notification settings
  as "Alerts, sounds off" and "Alert level changes, sounds off".
- **Every Beacon sound** follows the mode: alerts of any priority (8 too), reminders, the
  alert-level chime and Setup's test alert. `AlertSound.play`/`playRaw` log "not played: … (mode)".
- **Shown everywhere, so it isn't forgotten**: the button turns amber (outline for vibration only,
  filled for off) with a bar under the IC date; the standby screen shows the sign under the date;
  the status notification (also on the lock screen) ends in "· Vibration only"/"· Sounds off"; the
  widget puts the sign before the connection; the alert screen adds "this alert made no sound" or
  "this alert was silent". The amber is one fixed colour (`Schemes.AMBER`), not the scheme's `alt`,
  which is gray offline and yellow in hazard. The wallpaper doesn't show it (as in the mock).
- **Not automatic**: no timer back to on. If forgetting turns out to be a problem, a "for 1 hour"
  option would be the next step.

### File map (sound modes)

| File | What |
|---|---|
| `SoundMode.kt` (new) | `SoundMode`, `Sound.set`, the button with its menu, the home bar, the standby sign, the icons |
| `Prefs.kt`, `BeaconState.kt`, `AlertDispatcher.restore` | `soundMode`, kept and restored |
| `AlertSound.kt` | `mutedByMode`: no sound outside On |
| `Notifications.kt` | The two still channels; the status line's sign |
| `HomeScreen.kt`, `Standby.kt`, `AlertActivity.kt`, `BeaconWidget.kt` | The button, bar, signs and alert note |
| `Theme.kt` | `Schemes.AMBER` |
| `app/src/test/…/SoundModeTest.kt` (new) | What each mode does |
| `BeaconApp.kt`, `BeaconService.kt` | `startConnectionIfMissing`, `BeaconService.isRunning`: the update fix |
| `app/build.gradle.kts` | 0.2.2 (versionCode 7) |

## Phase 4 — the lock screen (2026-12-14)

Two opt-in ways to have Beacon on the lock screen, both off by default and both in Setup under "Lock
screen", from the approved mock `../beacon-phone-mock/lockscreen.html`. Neither needs Good Lock or
LockStar (the widget on the lock screen does: see the plan).

- **Standby screen** (`Standby.kt`): when the screen turns on while the phone is locked, Beacon opens a
  full screen over the lock screen without unlocking it: its own clock (ProFont) and the IC date, the
  alert level, what's active with its page text, portal and canopy, the last three broadcasts. In the
  active broadcast's colours; gray with a "Not connected since …" banner and the last known state
  faded while offline. A tap or a swipe up closes it and leaves the phone's own lock screen (PIN,
  fingerprint, other apps' notifications); Home, unlocking, or the screen turning off close it too.
  Setup offers **Off** (the default), **Always**, or **Only during an alert** (an active broadcast of
  priority 3 and up; it closes itself at All clear).
- **Beacon wallpaper** (`BeaconWallpaper.kt`): a live wallpaper drawn with Canvas: Beacon's background
  with a faint grid and a card a third of the way down with the IC date, the alert level or the active
  alert (title, priority, since, text, level), the connection, and portal and canopy. Redraws when
  Beacon's state changes, gray while offline. Set in Android's own wallpaper picker, which Setup's SET
  button opens; Setup shows ✔ once Beacon is the home or lock wallpaper.

### Status

- **0.2.0 builds** (debug, scantest, release); `lintDebug` 0 findings; 22 unit tests pass (4 new in
  `StandbyTest`, 4 `BeaconApiTest` skipped without servers).
- **Play Protect: `SAFE`** (2026-12-15): the scantest build of 0.2.0, installed from the phone's Files
  app, got `JIT scan response: {"verdict":"SAFE"}`, "Display over other apps" and all.
- **On the S24 FE since 2026-12-15 10:17 (0.2.0, over USB); both work** ("Standby screen is good",
  "wallpaper is good"). The update reconnected by itself this time. From the log:
  - The standby screen opened on every screen-on while locked (6 of 6), never blocked by Android.
    It shows 0.3–1.1 s after the screen turns on (event log `screen_toggled` 1 → `reportDrawFinished`),
    so the phone's own lock screen shows briefly first. Its colours followed a priority 3 broadcast
    and All clear.
  - Swipe up closed it every time. **Home** on it put it behind the lock screen without closing it
    (Android trimmed it 11 s later); since then it closes itself on Home (`onUserLeaveHint`, in the
    next build after 0.2.0).
  - **The fingerprint doesn't work while the standby screen shows**: swipe first, then fingerprint
    (expected, see Decisions). Hence 0.2.1's "Only during an alert" mode and tap-to-close. Not tried
    yet: the offline (gray) state.
- **0.2.1 builds** (lint 0 findings, 24 unit tests, 6 of them `StandbyTest`), not installed yet: the
  standby mode (Off / Always / Only during an alert; 0.2.0's "on" becomes Always), tap-to-close,
  close at All clear in alert-only mode, and close on Home. No new permission or wording, so no new
  Play Protect check was needed for it.
  - The wallpaper is set (`dumpsys wallpaper`: `BeaconWallpaperService`) and follows Beacon's state.

### Decisions

- **Opened by the service on `SCREEN_ON`**, not ahead of time on `SCREEN_OFF`: simpler, and nothing
  shows on an unlocked phone (the lock may come seconds after the screen goes off). The cost may be a
  moment of the phone's own lock screen before Beacon's appears; check on the phone.
- **Closes on screen off** and opens fresh on the next screen on, so it never lingers over an unlocked
  phone. `onResume` also closes it when the phone is no longer locked.
- **Never over a full-screen alert**: not while an alert screen exists (`AlertActivity.isOpen`), nor
  within 10 s of a full-screen alert being posted (the alert turns the screen on, which fires
  `SCREEN_ON`, possibly before its screen has opened). An alert that arrives while the standby screen
  shows opens on top of it; after Dismiss the standby screen is back.
- **Tap or swipe up just closes it** (no `requestDismissKeyguard`, which would jump to the PIN pad): the
  phone's own lock screen follows, where fingerprint and face unlock work as always.
- **No fingerprint while it shows** (confirmed on the S24 FE): Android's lock screen only listens for
  fingerprints while it is visible, or for system apps that ask; an app covering it can't. Every
  lock-screen replacement has this. So there is a mode: **Only during an alert** keeps the phone's own
  lock screen (and the fingerprint) the rest of the time, with the wallpaper showing Beacon's state
  behind it. "During an alert" means an active broadcast of priority 3 and up (reminders don't count);
  the standby screen then closes itself at All clear. The user keeps Always on their own phone.
- **Mock left out:** the "2 other notifications" chip; counting other apps' notifications needs
  notification access, which isn't worth asking for.
- **Wallpaper card at 30 % of the height**, under the lock screen clock; one layout for home and lock.
  It reports its colours to Android (dark), so the system clock and icons stay light.
- **Texts in `strings.xml`**, as for Phase 2: Play Protect scored wording in the code.

### Risks and gotchas

- **Play Protect.** "Display over other apps", a screen over the lock screen opened on screen on:
  exactly what scareware does. Scan-check the scantest build before installing (Play Protect section).
- **Background activity starts.** Android only lets the service open a screen from the background
  because the app holds "Display over other apps". If a future Android narrows that, the log shows
  "screen on: opening the standby screen" without a following "shown"; logcat then has a
  "Background activity launch blocked" line.
- **Live wallpaper on One UI**: whether the S24 FE offers it for the lock screen alone or only home
  and lock together is unknown. Setup leaves the choice to Android's picker.
- `SCREEN_ON` can only be received by a registered receiver, so the standby screen depends on the
  service running (it does whenever Beacon is connected or reconnecting).

### Test on the phone (Phase 4)

1. Setup → Lock screen → Standby screen Always: the "Display over other apps" row appears with FIX;
   fix it. With "Only during an alert": no standby screen until a priority 3+ broadcast, which then
   shows on the next screen-on; All clear closes it.
2. Lock the phone, turn the screen on: Beacon's standby screen, clock and IC date; swipe up → the
   phone's own lock screen. Turn on with fingerprint / face: straight into the phone, no standby left.
   Note any flash of the phone's lock screen first.
3. Send a priority 3–7 broadcast from beacon-test with the phone locked, then turn the screen on: the
   standby screen in that broadcast's colours with its text. Priority 8: the alert screen takes over
   (not the standby screen); Dismiss → standby screen. Clear: back to standby colours.
4. Airplane mode, wait, turn the screen on: gray, "Not connected since …", faded state.
5. Setup → Beacon wallpaper → SET: Android's preview; set it (lock screen if offered). Change the alert
   level and send a broadcast: the wallpaper follows. Check Setup shows ✔.
6. Battery over a day with the standby screen on (the log's hourly heartbeat).
7. The app log (`run-as … cat files/beacon-log.txt`) has `standby` lines for every open and close.

### File map (Phase 4)

| File | What changed |
|---|---|
| `Standby.kt` | New: `Standby.decide`/`onScreenOn`, `StandbyActivity`, the standby screen |
| `BeaconWallpaper.kt` | New: `BeaconWallpaperService` and its `WallpaperPainter` |
| `BeaconService.kt` | Registers the `SCREEN_ON` receiver that calls `Standby.onScreenOn` |
| `AlertActivity.kt` | `isOpen`, so the standby screen keeps out of the alert's way |
| `AlertDispatcher.kt` | Notes when a full-screen alert (also the test alert) is posted |
| `SetupScreen.kt` | "Lock screen" section: standby mode, overlay check, wallpaper SET (`ActionRow`) |
| `HomeScreen.kt` | `StatusTile`, `PriorityBadge`, `pageText` now `internal`, shared with the standby screen |
| `Prefs.kt` | `StandbyMode` and `standbyMode` (0.2.0's `standby_screen` switch reads as Always) |
| `AndroidManifest.xml` | `SYSTEM_ALERT_WINDOW`, `StandbyActivity`, the wallpaper service, live wallpaper feature (optional) |
| `res/xml/beacon_wallpaper.xml`, `res/drawable/wallpaper_thumbnail.xml` | The wallpaper's picker entry and preview |
| `res/values/strings.xml` | Standby, wallpaper and Setup texts |
| `app/src/test/…/StandbyTest.kt` | When the standby screen shows, what counts as an alert |
| `app/build.gradle.kts` | 0.2.0 (versionCode 5), 0.2.1 (6): standby mode, tap, close on Home |

## Phase 2 — the app MVP (2026-12-14)

An Android app (Kotlin, Compose, minSdk 26, targetSdk 36 since 0.1.3) that listens to Eos Frontier's Beacon and
turns its broadcasts into phone alerts: full screen over the lock screen from priority 8, a heads-up
notification for 3–7, a chime for 1–2, Beacon's own sounds, and a widget. The band (Gadgetbridge) gets
the alert notifications like any other app's. It only listens: nothing is ever sent to Beacon.

Built from the Phase 0 spike (`../eos-beacon-phone-spike`, its notes in its `NOTES.md`) and the
approved mock (`../beacon-phone-mock`, https://mock.gemberkoekje.nl/beacon-phone/).

### Status

- Builds; `lintDebug` has 0 findings; 17 unit tests pass, 5 of them against two real local Beacons
  (eos-beacon#38's branch and master).
- **Installed on the S24 FE (0.1.0)**: alerts of priority 3 and up sound. Priority 1–2 chimes stayed
  quiet, most likely because the phone was on mute (see Sound). 0.1.1 adds the "Every broadcast"
  option and a log line per sound to confirm. The rest of "Test on the phone" below is still open.
- **Phone tests 2026-12-14 (0.1.2 on the S24 FE, beacon-test):** every priority alerts as designed
  and every alert buzzes the band; home follows the alert level; All clear closes the alert screen at
  once; airplane mode during an alert, then back: the alert arrives on reconnect; the lock-screen
  widget changes colour (but is small and its text squeezed: Phase 4). **Phone restart: the
  connection came back but alert sounds stayed silent**, Android 17's background audio hardening
  (see Gotchas). **0.1.3 (target Android 16) fixed it**: after a restart, without opening the app,
  every alert played and logcat had no `AudioHardening` mute.
- **The band skips alerts while the phone's screen is on.** After that restart no alert buzzed: the
  screen was still on (10-minute timeout), and Gadgetbridge logged "Not forwarding notification,
  screen seems to be on and settings do not allow this" for each one (Gadgetbridge's own setting; it
  was connected and received them). With the screen off, every alert buzzed. A full-screen alert
  turns the screen on itself; so far the band got it first, but that is a race to keep an eye on.
  Read Gadgetbridge's view with `adb logcat --pid=$(adb shell pidof nodomain.freeyourgadget.gadgetbridge)`.
- **The silent status notification does not buzz the band** (mock question settled): with the screen
  off, Gadgetbridge forwarded only the alert ("Processing notification … source: nl.eosfrontier.beacon")
  and ignored the status notification's updates and Samsung's group summary ("local only"). All clear
  cancels the alert, and Gadgetbridge then deletes it from the band too.
- **Overnight test 2026-12-14/15 (0.1.3, beacon-test).** The phone was on the charger overnight
  (Samsung's battery protection held it at 80 %), so the night tested the connection, not battery or
  deep Doze. The connection held from 21:00 to 09:49 with two short drops, both when the phone's
  network changed: 02:22 (14 s offline) and 03:38 (0 s). beacon-test was up all night (0 restarts) and
  logged both reconnects. **On battery from 07:23 to 09:49** (2 h 26 min, screen on about 1 h), with
  Doze from 07:25 to 08:25: no disconnect, the 08:56 alerts arrived, and Beacon used 0.15 mAh of the
  phone's 175 mAh drain (about 0.1 %), 2.6 s of CPU, 106 KB in / 63 KB out over Wi-Fi. No night on
  battery: the phone has to stay usable in the day (decision 2026-12-15); a forced Doze test and a
  normal day's battery statistics replace it. Read those with `adb shell dumpsys batterystats` (the
  stats reset when the phone leaves the charger) and the app log's heartbeats.
- **Forced Doze test 2026-12-15 (0.1.3, beacon-test): alerts arrive in Doze, at once.** Over USB:
  `adb shell dumpsys battery unplug`, screen off (`input keyevent KEYCODE_SLEEP`), then
  `dumpsys deviceidle force-idle light`; afterwards `dumpsys deviceidle unforce` and `dumpsys battery
  reset`. With the screen off in light Doze (and battery saver on), every broadcast reached the phone
  within a second of beacon-test sending it (server log `[broadcast] sent => …`, in UTC): priority 8
  (alert screen, sound, band), priority 6 (sound, band), All clear (cleared, also on the band).
  **Deep** Doze couldn't be forced: Android won't enter it within an hour of an alarm clock
  (`min_time_to_alarm`, here Samsung Clock's 11:00 alarm), and `force-idle` then stops at
  `QUICK_DOZE_DELAY`. Light Doze is what a phone in a pocket gets in the day; deep Doze (the phone lying
  still) ran unforced on 2026-12-15 07:25–08:25 without a disconnect, but no alert was sent in it.
- **Band and the full-screen alert: the race is real but was won.** Gadgetbridge forwarded the
  priority 8 alert 0.4 s before the alert screen turned the screen on (10:14:59.395 vs .803). A second
  alert while the alert screen is on doesn't reach the band ("screen seems to be on"); the first one did.
- **Play Protect: solved in 0.1.2** (see below). Beacon's alarming in-game wording written into the
  code tipped Google's cloud scan; with the texts in `res/values/strings.xml` the scan says `SAFE`.
  0.1.2 also keeps sound clips in memory instead of cache files.
- Nothing committed yet; no GitHub repo yet.

### Decisions

- **Default address `https://beacon.eosfrontier.space`**, changeable in Setup for testing; Setup
  offers a link back to the live Beacon when another address is set. An empty field means the default.
  `https://` is added when no scheme is typed; debug builds also allow `http://` (for a Beacon on the
  PC), release builds don't.
- **Works with and without eos-beacon#38.** With it, the server applies the priority rule, sends the
  sound with each broadcast and ends timed broadcasts with one reset. Without it (the live Beacon until
  #38 merges), the app reads the catalogue from `broadcasts.js` + `/get-video-broadcasts`, the sound from
  each alert page, applies the screens' priority rule itself, and relies on the screens' resets, with a
  local fallback (below).
- **Catch-up on connect.** After every (re)connect (and after Beacon's `F5`), the app compares Beacon's
  `lastBC` with what it shows: an alert sent while offline still alerts, a missed All clear still
  clears, and an alert already shown (also before an app restart: the active broadcast is persisted)
  doesn't alert again.
- **Local expiry fallback.** A timed broadcast without an All clear 5 s after its duration goes back
  to standby on the phone. The page that ran out is remembered, so a Beacon without #38 (which keeps
  it as `lastBC`) doesn't raise it again on every reconnect.
- **Sound.** All notification channels are silent; the app plays Beacon's own clip (`AlertSound`),
  cached in the app's cache folder and prefetched on unmetered networks. Full-screen alerts use the
  alarm stream (unless "Sound in silent mode" is Never) and fall back to a bundled alarm when the page
  has no clip. "Sound in silent mode" decides which broadcasts use the alarm stream (heard on
  silent): Every broadcast, Priority 3 and up (the default), Full-screen alerts only, or Never. The
  rest use the notification stream, which silent and vibrate mute; Setup says so under Reminders.
  Each sound is logged with its stream and whether the phone's ringer setting lets it be heard. A
  clip plays as many times as the page says, at most 60 s.
- **Alert level changes** get their own notification and Beacon's `loghide.ogg` (not over an alert's
  own sound, which usually comes with it). The first level seen after install doesn't notify.
- **Dismiss is local** (mock decision): it closes the alert screen and its notification on this phone
  and stops the sound; the alert stays on home, the widget and the status notification until All clear.
- **Test alert** is local only, after 5 s (time to lock the phone), attack colours, bundled sound.
- **Not played on phones:** PA announcements and `playAudioFile` clips from the admin panel (logged).
- **Setup additions to the mock:** a SAVE button by the address, a Start/Done button next to the test
  alert, a "Share the connection log" link, and the Never option for full screen.
- **No backups** (`allowBackup=false` plus exclude-all rules): settings take a minute, the rest is
  live state.

### Gotchas

- **Android 17 mutes background sound for apps targeting 37** unless the foreground service has
  "while-in-use", which Android only grants when the service starts while the app is on screen
  (https://developer.android.com/about/versions/17/changes/bg-audio). Our service starts from the
  boot or update receiver, or is restarted by Android, so after a phone restart the app logged
  "playing …" while the system muted it. Logcat shows it as `AudioHardening background playback
  muted for nl.eosfrontier.beacon (…) level: full` (full = a foreground service without
  while-in-use), and `adb shell dumpsys activity services nl.eosfrontier.beacon` as
  `mAllowWiu_noBinding=DENIED`. Fixed by `targetSdk = 36` (Android 17 then only asks for a
  foreground service). If a future Android applies the rule to every app, the fallback is to let the
  system play alert sounds as notification sounds.
- **An app update can leave the app stopped.** During `adb install -r` of 0.1.3 the system
  force-stopped the package a second time just after queuing `MY_PACKAGE_REPLACED`, which cancels it
  (`dumpsys activity broadcasts`: `SKIPPED … reason:mBroadcastConsumerSkip`), so the connection
  didn't come back until the app was opened. A race in the installer, not seen with 0.1.2's update.
  After an update, check the status notification is back, or open the app. **Again with 0.2.1**
  (2026-12-15 10:40: `MY_PACKAGE_REPLACED` enqueued, never dispatched), so 2 of the 4 `adb install -r`
  updates so far. The process did start (Android re-bound the Beacon wallpaper), only the connection
  didn't; opening the app fixed it. **Fixed in 0.2.2**: `BeaconApp.onCreate` checks 5 s after any
  process start (wallpaper, widget update) whether the service runs, and starts it if not (allowed
  from the background because the app is exempt from battery optimisation). It worked on the 0.2.2
  install itself, the third lost update broadcast.

- Beacon's catch-all answers unknown paths with its 404 page **and status 200**. So `/api/broadcasts`
  must be checked for JSON (a Beacon without #38 returns HTML), and sound downloads refuse
  `text/html`.
- Beacon emits the new `lastBC` (`updateDynamicData`) just **before** `broadcastReceive`. Right after a
  connect the catch-up can therefore beat the broadcast itself; a 10 s duplicate window stops a double
  alert.
- Alert pages contain commented-out markup and code (Standby's beep, an old lunch text): comments are
  stripped before reading text or `generateAudioPlayer(...)`.
- Android's `org.json` is a stub in local unit tests (returns defaults); the real `org.json:json` is a
  `testImplementation`.
- Windows PowerShell 5's `Set-Content -Encoding utf8` writes a BOM, and Gradle refuses a version
  catalog that starts with one. Edit build files with Python or the Edit tool instead.
- `Handler.postDelayed(Runnable, token, delay)` needs API 28; `postAtTime(Runnable, token, uptime)`
  works on 26. Uptime stops in deep sleep, so the local expiry can run late.
- Lint's DataExtractionRules check wants `fullBackupContent` as an XML resource, not `"false"`.
- Compose's value-based `BasicTextField` is deprecated; Setup uses the `TextFieldState` one.

### Play Protect (solved, 2026-12-14)

**Outcome.** Google's cloud scan scores the app's own code, and the score tipped over on Beacon's
in-game wording written into it: the portal status texts ("Multiple external requests detected.
Please stand by.", "Portal network unstable. Package loss may occur.", …) and the alert labels
DANGER/WARNING, in an app that shows full-screen alerts over the lock screen. The same app with only
those strings replaced passed (test 10). It is a score, not one rule: stripping half the code (test 9)
or minifying (test 8) also passed, while removing any single part of the code (5–7) did not. Fix:
those texts are string resources (`res/values/strings.xml`, with a comment saying why), `StatusText`
and `labelFor` carry resource ids, and release builds are minified with R8. **Keep alarming wording
out of the code** (resources or from Beacon), and treat any new scary text as a scan risk.

Play Protect's install scan blocks 0.1.0 as "Harmful app blocked" (no category given; "Install anyway"
works). The Phase 0 spike passed the same scan. Both are debug builds with the same key and the same
build-generated `android.*` stub classes. What the app adds over the spike: a boot receiver
(`RECEIVE_BOOT_COMPLETED`), `http://` allowed in debug builds, sound downloads and log sharing.
Google's guidance names no such trigger (its hard rules are SMS, notification-listener and
accessibility permissions, which the app doesn't use).

Experiments, each a new app id so the scan treats it as unseen (install, read the verdict, uninstall
without opening):

1. **"Beacon test"** (`scantest` build type, `.scantest`): no boot receiver, no `http://`
   (`app/src/scantest/`). **Still flagged**, so neither is the trigger on its own.
2. Not the domains' reputation: Safe Browsing finds nothing unsafe on `eosfrontier.space`,
   `beacon.eosfrontier.space` or `api.eosfrontier.space` (checked 2026-12-14).
3. Round 2 (2026-12-14):
   - **"Spike rescan"** **passed**: the spike's own code, rebuilt as `nl.eosfrontier.beaconspike.rescan`
     with the same debug key. So not the key and not Google's side: something in the app's own code.
   - **"Beacon test 2"** (`.scantest2`) **flagged**: round 1 plus no eosfrontier.space string in the APK
     (the live Beacon default and Watchtower's URL became build settings, `buildConfigField` in
     `app/build.gradle.kts`, which round 2 set to `example.org`). So not the addresses either.
4. Round 3 (2026-12-14). A dexdump diff of the framework calls our own code makes (spike vs app)
   left two suspects: **sound clips downloaded into files** (OkHttp stream → `FileOutputStream` →
   `renameTo`, the shape of a "dropper"), and `PackageManager.getPackageInfo` (for the version in the
   log). The rest is ordinary (notification styles, ringer mode, widget colours, metered check).
   - **"Beacon test 3"** (`scantest`, `.scantest3`, = the repo now): the real app, boot receiver and
     addresses included, with clips **kept in memory** (`BeaconApi.fetchClip` + a `MediaDataSource`,
     16 MiB LRU in `AlertSound`; no file writes besides the log) and the version from `BuildConfig`.
   - **"Beacon test 4"** (`.scantest4`, scratchpad copy): the real app with only the `BuildConfig`
     version change; clips still go to files.
   - **Both flagged** (cloud scan `POTENTIALLY_UNWANTED`, `generic_malware`). So neither the file
     downloads nor the package lookup. The in-memory clips stay anyway (no cache files to manage).
5. What is left: the manifests are near-identical (attribute diff: the app only adds the boot
   receiver and backup rules), and the bundled libraries are identical class for class. The
   difference is our own ~2,900 lines against the spike's ~1,700. Their strings include Beacon's
   in-game status texts ("Multiple external requests detected. Please stand by.", "Portal network
   unstable. Package loss may occur.", "Connectivity issues", "Maintenance required") and the alert
   labels DANGER/WARNING, none of which the spike had: alarming system-style wording on full-screen
   alerts over the lock screen reads like scareware.
6. Round 4 (2026-12-14): six variants of test 3's code, built by `make_round4.py` in the session
   scratchpad (stubs keep each file's public functions and empty their bodies, so that code leaves
   the dex): **5** no Beacon fetching (`BeaconApi`, `PageParser`); **6** no setup or home screen
   (`SetupScreen`, `HomeScreen`, the permission fixes and log sharing); **7** no alert screen or
   handling (`AlertActivity`, `AlertDispatcher`); **8** minified with R8 (one dex, a quarter of the
   size); **9** core only (5 + 6 + 7 and the widget); **10** the full app with only the status texts
   and alert labels replaced by "State n"/"Label n". Results: **5, 6, 7 flagged; 8, 9, 10 safe.**
7. Fix in the repo: the wording moved to `strings.xml` (code holds none of it; `aapt2 dump strings`
   finds it in the resources) and release builds minified. **"Beacon test 11"** (`.scantest11`, the
   repo, debug build, not minified) checks whether text in resources is safe too: **`SAFE`**. So
   wording in resources is fine; only wording in the code counts.

**Reading the verdict over USB** (phone in developer mode, USB debugging on). Play Protect logs it
under the `Finsky` tag: `adb logcat -d | grep "VerifyApps"`. An install from the phone (Files app →
`com.google.android.packageinstaller`) first asks Google about the APK; an unknown one gets
`response=9` and then a cloud scan, logged as `JIT scan response: {...}`. That cloud scan is what
blocks us: the app and "Beacon test" got `{"verdict":"POTENTIALLY_UNWANTED", "threatType":
"generic_malware", "upload":true}`, the spike rescan `{"verdict":"SAFE"}`. The on-phone content scan
("APK Analysis") gave verdict 0 (clean) for all of them, Beacon test 2 included. The log is a
rolling buffer: Play Protect's lines go back about an hour on this phone (5 MiB), so read it soon
after an install. After the 0.1.1 verdict the Play Store queued the whole APK for upload ("Adding apk
for upload: nl.eosfrontier.beacon:2"), so Google looks at it more closely; the verdict may still change.

Play Store logging was turned up with `adb shell setprop log.tag.Finsky VERBOSE` (and
`log.tag.VerifyApps`); it resets on reboot.

**`adb install` does not test this**: a shell install got `response=0` at once and no cloud scan
(test 3 on 2026-12-14). Push the APK instead and install it from the phone's Files app:
`MSYS_NO_PATHCONV=1 adb push app.apk /sdcard/Download/` (in Git Bash; without the variable it
rewrites `/sdcard/...` into a Windows path and the file never arrives).

**Checking a future build:** the `scantest` build type stays for this (`assembleScantest`,
"Beacon scan test", `.scantest`, installs next to the real app). Push it to the phone, install it from
the Files app, read `JIT scan response` from logcat, then uninstall it. Worth doing before handing an
APK to anyone, and after adding alarming text. If a build is ever flagged without a cause we can
fix, appeals go to https://support.google.com/googleplay/android-developer/contact/protectappeals

### Known limits

- The clip repeats back to back; the screens restart theirs every 2 s.
- An alert caught up after a reconnect gets the reconnect time as "Received".
- A timed alert restored after an app restart gets no local expiry timer (the next catch-up or reset
  handles it).
- Releases are signed and built by GitHub from a version tag (see "Releasing"); the first was 0.2.7.
- beacon-test ran eos-beacon `c8d507d` (All clear with `twobeep.ogg`) until Gemberkoekje/gembernodes#358
  moved it to #38's head `56a28a7` (live 2026-12-14 19:32): 41 broadcasts, 32 with a sound, Standby
  silent. The app ignores sounds on resets either way.

### Build and test

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio1\jbr"   # the "Android Studio" (no 1) JBR is broken
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat assembleDebug lintDebug testDebugUnitTest
```

The APK is `app/build/outputs/apk/debug/app-debug.apk`.

`BeaconApiTest` also runs against real Beacons when given them (skipped otherwise). From
`../eos-beacon-phase1` (#38) and `../eos-beacon` (master), each with the made-up test config:

```powershell
# in two terminals
$env:PORT = "5098"; node -r C:/git/eosfrontier/eos-beacon-phone-spike/server-tests/config-hook.js index.js   # in eos-beacon-phase1
$env:PORT = "5099"; node -r C:/git/eosfrontier/eos-beacon-phone-spike/server-tests/config-hook.js index.js   # in eos-beacon
.\gradlew.bat testDebugUnitTest "-PbeaconTestUrl=http://localhost:5098" "-PbeaconLegacyUrl=http://localhost:5099"
```

`PageParserTest` reads Beacon's real alert pages from `../eos-beacon-phase1` or `../eos-beacon` when
either sits next to this repo.

### Test on the phone

Uninstall the spike first (`nl.eosfrontier.beaconspike`), or both will alert. Never send test alerts on
the live Beacon: point the app at beacon-test (`https://beacon-test.gemberkoekje.nl`) or a local Beacon.

1. First start: Setup shows `beacon.eosfrontier.space` and "✔ connected". Fix every ✘; on Samsung also
   add Beacon to Never sleeping apps.
2. Test alert, then lock the phone: the attack-coloured alert takes over the lock screen with sound, and
   the band buzzes.
3. On beacon-test, from the admin panel: a priority 8+ broadcast (full screen, Beacon's clip), 3–7
   (heads-up with clip), 1–2 (chime; muted in silent mode), then Clear (the alert screen closes).
   Change the alert level, portal and canopy, and watch home and the widget follow.
4. Airplane mode during an alert, send All clear, airplane mode off: the phone clears on reconnect.
5. Restart the phone: the connection comes back without opening the app.
6. Put the widget on the home screen and, via Samsung's editor or LockStar, the lock screen.
7. ~~Does the silent status notification buzz the band?~~ No (2026-12-14, see Status).
8. Leave it overnight **unplugged** and read the log for Phase 0 tests 1 and 5. Done 2026-12-14/15 on
   the charger (see Status): the connection held; a night on battery is still to do.

### File map

| File | What it does |
|---|---|
| `BeaconApp.kt` | Log, notification channels, restores the persisted state |
| `BeaconService.kt` | Foreground service: socket, reconnect backoff, catch-up, catalogue, IC date, logging |
| `BeaconSocket.kt` | Minimal listen-only socket.io client on OkHttp (from the spike, unchanged) |
| `BeaconApi.kt` | HTTP: catalogue (API or `broadcasts.js`), alert-page text and sound, clips into memory, IC date |
| `PageParser.kt` | Pure Kotlin: comment stripping, page text, sound, `broadcasts.js`, address normalising |
| `AlertDispatcher.kt` | Priority rule, catch-up, local expiry, level changes, test alert; picks notification and sound |
| `AlertSound.kt` | Plays Beacon's clips from an in-memory cache, repeat count, alarm or notification stream |
| `Notifications.kt` | Channels (status, alerts, reminders, level) and their notifications |
| `AlertActivity.kt` | The full-screen alert over the lock screen (mock screens 2–3) |
| `HomeScreen.kt` | Home (mock screen 1), in the active broadcast's colours |
| `SetupScreen.kt` | Setup and settings (mock screen 6), permission checks and Fix intents |
| `MainActivity.kt` | Setup on first start, then home; notification permission request |
| `BeaconWidget.kt` | The widget (mock screens 4–5), per-scheme backgrounds |
| `BootReceiver.kt` | Reconnects after a restart or app update |
| `Model.kt` | `Broadcast`, connection state, portal/canopy status (as string resource ids), alert-level parsing |
| `res/values/strings.xml` | App and widget strings, and Beacon's status texts and alert labels (kept out of the code: Play Protect) |
| `app/build.gradle.kts` | `scantest` build type (Play Protect experiments), release minified with R8 (`proguard-rules.pro`) |
| `BeaconState.kt` | Live state shared by service, screens, notifications and widget |
| `Prefs.kt` | Settings and the persisted active broadcast, recent list and alert level |
| `Theme.kt` | Beacon's colour schemes, fonts, Panel/Pill/Button |
| `AppLog.kt` | Logcat plus `beacon-log.txt`, shareable |
| `app/src/debug/AndroidManifest.xml` | Allows `http://` in debug builds only |
| `app/src/test/…` | `PageParserTest`, `ModelTest`, `BeaconApiTest` |
