# Kyklop for Android

Android version of Kyklop, a native app with a clean, modern interface for controlling robot vacuums running [Valetudo](https://valetudo.cloud).
The app works exclusively on your local home network – no account, no cloud, no tracking.

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/1-light-dark-dark.png">
    <img src="docs/screenshots/1-light-dark-light.png" alt="Cleaning tab in light and dark mode" width="400">
  </picture>
</p>

- **Cleaning:** status, cleaning options, room, zone, and target selection on the map
- **Routines:** Valetudo timers, startable immediately or on a schedule
- **Options:** robot options, quirks, map editor, consumables, and updates
- **Design:** clean, modern interface following Google's Material Design 3 guidelines

## Screenshots

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/2-map-dark.png">
    <img src="docs/screenshots/2-map-light.png" alt="Modern map with rooms, zones and targets" width="200">
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/3-routines-dark.png">
    <img src="docs/screenshots/3-routines-light.png" alt="Routines with schedules" width="200">
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/4-options-dark.png">
    <img src="docs/screenshots/4-options-light.png" alt="Robot options and quirks" width="200">
  </picture>
</p>

Kyklop is also available for iPhone: [kyklop-ios](https://github.com/scriptor-ger/kyklop-ios).
The iOS app is the reference for this version; the sync status is in `IOS_SYNC.md`.

## Installation

Requirements: **Android 12 or newer**. Phone and robot vacuum must be on the same network.

Kyklop is currently distributed as a signed APK via the [releases](https://github.com/scriptor-ger/kyklop-android/releases)
of this repository. A release on [F-Droid](https://f-droid.org) is planned for 2027.

### Install and update automatically (recommended)

With [Obtainium](https://obtainium.imranr.dev) you are notified about new versions and install them with
one tap.

1. Install Obtainium (download on the Obtainium website or via F-Droid).
2. In Obtainium, tap **Add App**.
3. Enter this address as the source:
   ```
   https://github.com/scriptor-ger/kyklop-android
   ```
4. Tap **Add**, then **Install**.

If you previously added `https://github.com/scriptor-ger/kyklop_apk` in Obtainium, change the source to the
address above. The APKs are signed with the same key, so the update installs normally and your settings
are kept.

### Install manually

1. Download `kyklop-<version>.apk` from the [latest release](https://github.com/scriptor-ger/kyklop-android/releases/latest).
2. Open the file and allow installation from this source.
3. To update, install the new APK over the old one; your settings are kept.

### Verify authenticity

All APKs are signed with the same key. SHA-256 fingerprint of the certificate:

```
08:80:08:85:59:36:66:EC:CE:26:39:E6:E0:2E:5B:FD:8F:6C:1B:27:AB:C1:FF:68:E2:1D:F7:15:CB:76:F2:E8
```

## Building

Requirements: JDK 21, Android SDK (platform 37.1). Simply open the project in Android Studio, or:

```bash
./gradlew assembleDebug
```

The APK is then located in `app/build/outputs/apk/debug/`.

The legal notice of the official app (application ID `de.moritzclauss.kyklop`) is hosted at
[moritzclauss.de/impressum](https://moritzclauss.de/impressum). If you distribute the app under your own
application ID, it shows a legal notice inside the app instead: copy `legal.properties.example` to
`legal.properties` and enter your own details (the file is ignored by Git).

## Security

Please do not report security vulnerabilities in public issues. Use GitHub's
[private vulnerability reporting](https://github.com/scriptor-ger/kyklop-android/security/advisories/new)
instead; details are in [`SECURITY.md`](SECURITY.md).

## AI Disclosure

This app was developed with [Claude](https://claude.ai) (Anthropic), an AI coding assistant that wrote most of the code. Commits created with it carry a `Co-Authored-By: Claude` trailer.

## License

Copyright 2026 Moritz Clauß

The source code is licensed under the [Apache License 2.0](LICENSE).

The name "Kyklop" is not covered by this license (see section 6 of the license). The symbol in the app icon
comes from [Energy Icons](https://github.com/Sam-r-passmore/energy-icons) and is licensed under the
MIT License. The texts of the quirks come from [Valetudo](https://github.com/Hypfer/Valetudo)
(Apache License 2.0). Details and further third-party components in [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

Kyklop is an independent project and is not affiliated with the Valetudo project.
