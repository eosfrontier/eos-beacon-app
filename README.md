# Beacon phone app

An Android app for Eos Frontier players. It listens to
[Beacon](https://github.com/eosfrontier/eos-beacon), the larp's broadcast system, and turns its
broadcasts into phone alerts. A smartwatch or fitness band that shows the phone's notifications gets
them too.

- **Priority 8 and up:** a full-screen alert, also over the lock screen, with Beacon's own sound.
- **Priority 3 to 7:** a heads-up notification with Beacon's sound.
- **Priority 1 and 2:** a chime (muted while the phone is on silent, unless you change that).
- The alert level, the IC date, the portal and the canopy on the home screen and in a widget.
- Setup lets you choose from which priority alerts go full screen.
- Optional: a standby screen in front of the lock screen, and a Beacon live wallpaper.
- A speaker button: sound and vibration, vibration only, or off. Alerts still show when it's off.

It only listens. It never sends anything to Beacon and needs no login.

## Install

Android 8 or later.

1. Download the APK of the latest version from
   [Releases](https://github.com/eosfrontier/eos-beacon-app/releases) on the phone.
2. Open it. Android asks to allow your browser or file manager to install unknown apps; allow it.
   Google Play Protect may offer to scan the app first, which is fine.
3. Open Beacon. Setup checks what it needs (notifications, alerts over the lock screen, battery
   Unrestricted) and shows a ✘ for anything still to fix. Use **Test alert** to see and hear an alert.

The app doesn't update itself. When a newer version is out, a bar on its home screen says so and opens
the release page.

Every release is signed with Eos Frontier's key, certificate SHA-256
`F5:53:E4:93:93:81:8A:87:DD:56:5A:28:FB:55:B6:DA:B8:4E:CB:F9:FA:17:B3:29:F0:0C:B7:F5:C0:6A:23:75`.
Android only installs an update signed with the same key. Each release's notes show the fingerprint
too; to check a downloaded APK yourself: `apksigner verify --print-certs beacon-x.y.z.apk`.

## What it connects to

- The Beacon address in Setup (Eos Frontier's live Beacon by default): its live connection, the list
  of broadcasts, their pages and sounds.
- Eos Frontier's Watchtower, for the IC date.
- GitHub, at most every 12 hours, to see whether there's a newer version. It sends nothing about you.

No account, no analytics, no ads.

## When Beacon changes

The app has its own copy of Beacon's event names, fields and values (`BeaconCheck.kt`). When Beacon
sends something the app doesn't know, the app says "Beacon changed: update the app" on its home screen
and in its notification. On Beacon's side, `npm test` (`test/companion-app.test.js` in eos-beacon)
fails on a change that would break the app. Keep the two in step.

## Build

Needs JDK 17 or later (Android Studio's own works) and the Android SDK.

```sh
./gradlew assembleDebug lintDebug testDebugUnitTest
```

The APK ends up in `app/build/outputs/apk/debug/`. GitHub builds and tests every push and pull request
the same way (`.github/workflows/build.yml`). Releases are built and signed by GitHub from a version
tag (`.github/workflows/release.yml`); the steps are in NOTES.md, "Releasing".

[NOTES.md](NOTES.md) holds the design decisions, gotchas and phone test lists, version by version.
