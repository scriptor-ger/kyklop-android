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

## License

Copyright 2026 Moritz Clauß

The source code is licensed under the [Apache License 2.0](LICENSE).

The name "Kyklop" is not covered by this license (see section 6 of the license). The symbol in the app icon
comes from [Energy Icons](https://github.com/Sam-r-passmore/energy-icons) and is licensed under the
MIT License. The texts of the quirks come from [Valetudo](https://github.com/Hypfer/Valetudo)
(Apache License 2.0). Details and further third-party components in [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

Kyklop is an independent project and is not affiliated with the Valetudo project.
