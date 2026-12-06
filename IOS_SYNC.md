# Sync with kyklop-ios

## Status

Synced up to iOS commit: `ad2098a` (version 0.91, build 91) – applies to all rows with status "done" below.
All iOS files are ported.

## Progress of the Initial Port

| iOS | Android | Status |
|---|---|---|
| Main/MyApp.swift | main/MainActivity.kt | done |
| Main/ContentView.swift | main/ContentView.kt | done |
| Main/MainTabView.swift | main/MainTabView.kt | done |
| Main/RobotSwitcherMenu.swift | main/RobotSwitcherMenu.kt | done |
| Main/OnboardingView.swift | main/OnboardingView.kt | done |
| Main/SetupView.swift | main/SetupView.kt | done |
| Main/ValetudoDisplayText.swift | main/ValetudoDisplayText.kt | done (quirkTitle directly via optionen/ValetudoQuirkText.kt) |
| Main/UIUtilities.swift | main/UIUtilities.kt | done |
| AppTheme (Akzentfarbe) | ui/theme/AppTheme.kt | done |
| AppIcon.icon | res/mipmap-anydpi/ic_launcher.xml | done |
| Main/ValetudoHTTP.swift | main/ValetudoHTTP.kt | done |
| Main/ValetudoClient.swift | main/ValetudoClient.kt | done |
| Main/RobotStore.swift | main/RobotStore.kt | done |
| Main/RobotDiscovery.swift | main/RobotDiscovery.kt | done |
| Reinigung/HomeView.swift | reinigung/HomeView.kt | done |
| Reinigung/ConsumableViews.swift | reinigung/ConsumableViews.kt | done |
| Reinigung/NotificationsView.swift | reinigung/NotificationsView.kt | done |
| Reinigung/ManualControlSession.swift | reinigung/ManualControlSession.kt | done |
| Reinigung/ManualControlView.swift | reinigung/ManualControlView.kt | done |
| Reinigung/CleaningConfigurationView.swift | reinigung/CleaningConfigurationView.kt | done (SelectionRow lives in routinen/TimerDetailView.kt) |
| Localizable.xcstrings | res/values*/strings.xml (via tools/sync_strings.py) | ongoing, only texts in use |
| Karte/ValetudoMapModels.swift | karte/ValetudoMapModels.kt | done |
| Karte/ValetudoMapStore.swift | karte/ValetudoMapStore.kt | done |
| Karte/MapScene.swift | karte/MapScene.kt | done |
| Karte/MapCamera.swift | karte/MapCamera.kt | done |
| Karte/MapCanvas.swift | karte/MapCanvas.kt | done |
| Karte/MapObjects.swift | karte/MapObjects.kt | done |
| Karte/InteractiveMapView.swift | karte/InteractiveMapView.kt | done |
| Karte/MapEditorView.swift | karte/MapEditorView.kt | done |
| Karte/ObstacleDetailView.swift | karte/ObstacleDetailView.kt | done |
| Routinen/TimerListView.swift | routinen/TimerListView.kt | done |
| Routinen/TimerDetailView.swift | routinen/TimerDetailView.kt | done |
| Optionen/RobotView.swift | optionen/RobotView.kt | done |
| Optionen/RobotOptionsView.swift | optionen/RobotOptionsView.kt | done |
| Optionen/DoNotDisturbView.swift | optionen/DoNotDisturbView.kt | done |
| Optionen/QuirkViews.swift | optionen/QuirkViews.kt | done |
| Optionen/RobotInfoSheet.swift | optionen/RobotInfoSheet.kt | done |
| Optionen/ValetudoUpdateView.swift | optionen/ValetudoUpdateView.kt | done |
| Optionen/LegalViews.swift | optionen/LegalViews.kt | done |
| Optionen/MapSettingsViews.swift | optionen/MapSettingsViews.kt | done |
| Optionen/ValetudoQuirkText.swift | optionen/ValetudoQuirkText.kt (via tools/sync_quirk_text.py) | done |

## Android-Only Files

| File | Purpose |
|---|---|
| main/AppDefaults.kt | Counterpart of UserDefaults (Jetpack DataStore), same key names |
| main/KyklopApplication.kt | App-wide objects; splash screen until the settings are loaded |
| main/LocalNetworkAccess.kt | Runtime permission ACCESS_LOCAL_NETWORK (Android 17 and later) |
| main/UiText.kt | Texts that are only resolved in the UI |
| main/KyklopNavDisplay.kt | Central navigation with transitions as in Google apps (iOS: NavigationStack) |
| ui/theme/Color.kt, tools/generate_colors.mjs | Material color scheme derived from the iOS accent blue |
| legal.properties.example, BuildConfig.LEGAL_* | Legal notice details for builds with a different application ID, kept outside the repository (iOS: Config/Local.xcconfig and Info.plist) |
| tools/generate_robot_symbol.py | Generates ic_kyklop_robot.xml from the SF Symbol kyklop.robot of the iOS app |
| main/UIUtilities.kt: KyklopScreen, SectionHeader/-Footer, EmptyState | Android counterparts of the NavigationStack title, Section and ContentUnavailableView |
| res/values*/strings_android.xml | Texts worded differently on Android (e.g. "Android" instead of "iOS", app settings) |
| tools/material_symbols.txt, tools/fetch_symbols.py | Material Symbols with their mapping to SF Symbols |
| tools/sync_quirk_text.py | Generates optionen/ValetudoQuirkText.kt from the iOS file |
| main/UIUtilities.kt: SegmentSymbol.drawable | Mapping of the iOS room symbol names to Material Symbols |
| src/screenshotTest/.../ScreenPreviews.kt | Preview screenshots without an emulator |
| res/xml/network_security_config.xml | HTTP on the home network (iOS: NSAllowsLocalNetworking) |
| res/xml/data_extraction_rules.xml | Passwords are excluded from backups |

## Intentional Deviations

- Legal notice: the official app opens the legal notice on moritzclauss.de instead of showing it in
  the app, because F-Droid builds from the public source code and the provider details should not be
  part of the repository. Builds with a different application ID show the `LegalNoticeView` screen like iOS.
- Navigation: `NavigationSuiteScaffold` instead of `TabView`. Navigation bar on phones,
  navigation rail on tablets/foldables automatically.
- Symbols: Material Symbols instead of SF Symbols (`sparkles` → `auto_awesome`,
  `calendar` → `calendar_month`, `gearshape.fill` → `settings`).
- Local network access: a runtime permission requested by the UI instead of the automatic iOS prompt
  on the first search (`requestLocalNetworkAccess` is not needed).
- Discovery: Android only provides the TXT record and address after resolving; found robots
  briefly appear with their service name.
- Passwords: AES-GCM with a key in the Android Keystore instead of the keychain.
- Settings: DataStore instead of UserDefaults; `lastValetudoUpdateCheck` in milliseconds,
  `hiddenSegmentIDs` as a string set, `segmentSymbolNames` as JSON text.
- Error texts are `UiText` instead of final strings.
- Lists: Material `ListItem` with single-color symbols instead of colored icon tiles (SettingsTint).
- Sheets (add robot, notifications) are separate screens with a close or back action.
- Onboarding: before Android 17, the network access page is skipped (no permission required).
- Swipe to delete (notifications) via `SwipeToDismissBox`, with confirmation as in iOS.
- Map: colors from the Material color scheme instead of Apple system colors; panels as a Material
  surface instead of Liquid Glass; room symbols are stored under the same names as in iOS
  (e.g. `sofa.fill`) and shown as the matching Material Symbol.
- Map: areas and lines are drawn in map space, symbols, labels, handles, charger and robot in
  screen space (in iOS counter-rotated in map space); visually identical.
- Map: as in iOS, the camera is computed during a gesture from its state at gesture start plus the
  total translation and zoom; overscroll beyond the fitted map gives way damped and springs back on release.
- Map: in iOS the map continues below the translucent bars, blurred at the edges (Liquid Glass).
  Material 3 has an opaque top app bar and navigation bar; the map stays between them.
- Map editor: the hint lists the actions as an "or" list; from Android 13 on ICU formats it, before
  that "a, b or c" with the Android-only text `list_or_android`.
- Map: accessibility offers rooms, obstacles and objects as TalkBack actions
  (iOS: accessibilityChildren).
- Obstacle details and the room symbol picker as a bottom sheet (iOS: sheet and popover).
- Map editor: layer selection via a dropdown menu in the title (iOS: ToolbarTitleMenu); back cancels.
- Routines: "Add Routine" as an extended FAB (iOS: plus in the bar); editing as a full-screen page with
  close and check mark (iOS: sheet); context menu via long press as a dropdown menu.
- Editing a routine: weekdays as chips directly in the form (iOS: separate selection list), start time
  via the Material time picker, passes via minus/plus (iOS: stepper).
- Options: favorites via long press with a dropdown menu and as a TalkBack action (iOS: context menu,
  swipe and accessibility action); favorites carry a star after the title.
- Options: switch rows are tappable as a whole row (Material pattern); the Valetudo update is a
  separate screen with a badge on the download symbol when an update is available (iOS: sheet).
- Version numbers: the visible version (`versionName`) matches iOS `MARKETING_VERSION`; the build number
  (`versionCode`) is independent of iOS `CURRENT_PROJECT_VERSION`, because Android must increase it with
  every release and Android-only builds are possible. If a `versionName` is released again (Android-only
  release without a new iOS version), it gets an additional digit (0.78 → 0.78.1 → 0.78.2) so Obtainium
  detects the update; the next iOS version resets it (0.79).
- Generated texts are excluded from the lint spell check; spelling is maintained in iOS.
- Swipe to delete, confirmation dialogs and selection menus are centralized in UIUtilities.kt
  (SwipeToDeleteBox, DestructiveConfirmation, MenuOptionRow) and used the same way everywhere.
- No migration from the single-robot era (Android never had it).
- Privacy policy: section about the robot connection with an Android-specific text (password encrypted
  via the Android Keystore instead of the keychain, discovery via mDNS instead of Bonjour). Section
  "Backup via Google" with a link to Google's privacy policy instead of "Backup via iCloud"; unlike in
  iOS, the password is not part of the backup at all and is not transferred when moving to a new device.
- Changelog: only http and https links are clickable; obstacle photos are decoded at no more than
  2048 px per edge; the link to the Valetudo web interface never contains credentials.
- No cleanup of orphaned passwords at startup (iOS: the keychain survives deleting the app);
  on Android, uninstalling deletes all app data including the Keystore key. Likewise, there is no
  update-instead-of-delete when saving, because DataStore writes atomically.
- Licenses: additionally Material Symbols and the libraries (Jetpack, Kotlin, OkHttp), because Android
  ships them; THIRD_PARTY_NOTICES.md is extended accordingly.
- Changelog of a Valetudo update: a small custom Markdown renderer (headings, list items, bold, italic,
  code, links), line by line as in iOS.
- Redirects: checked by an OkHttp network interceptor (RedirectGuard); a disallowed redirect loses its
  target and fails (iOS: URLSession delegate).
- No switching passwords to "this device only" (iOS: keychain protection class): the Keystore key never
  leaves the device, and the password file is excluded from backups and device transfers.
- Note about the unencrypted sign-in as supporting text below the password field (iOS: section footer).
- Page transitions as Material "shared axis X" (new view from the right, the old one moves left and fades
  out; back and the predictive back gesture mirrored), centralized in KyklopNavDisplay; tab switches
  without sliding. iOS: NavigationStack push.
- Map with selection bar (rooms/zones/target): in portrait the map ends at the bar instead of
  continuing behind the glass bar as in iOS; in landscape the bar has its own surface background.
- Buttons on the map (fit, passes) as floating Material buttons (MapControlButton): white with a shadow
  in light mode as in Google Maps, a lighter gray with a ring in the background color in dark mode,
  because shadows are barely visible there. iOS: glass buttons.
- Selection menus (mode, fan speed …) open at the value on the right of the row (Material menu anchored
  to the triggering element); iOS: menu picker.
- Colors: complete Material 3 scheme derived from the iOS blue #007AFF (SchemeFidelity), without Material
  You. The key color is a consistent blue as in iOS: light #006FE8 (hue of #007AFF, darkened until a 4.5:1
  contrast is reached), dark #4B8EFF (close to #0A84FF) with dark text on blue buttons (iOS: #007AFF light
  and #0A84FF dark, each with white text).
- Robot switcher: a regular action at the far right of the top bar, right of the bell or update symbol
  (like the account switcher in Google apps); iOS: glass button at the top left. The symbol is the
  original `kyklop.robot` from iOS (`ic_kyklop_robot`, brought to a 2 dp stroke like Material Symbols
  with tools/generate_robot_symbol.py) in the default gray of the bar symbols (`onSurfaceVariant`)
  like the bell; iOS tints it in the accent color.
- Rows and the robot card that open a separate screen carry a chevron on the right
  (chevron_right, centralized via `OptionRow(navigates = true)`), like the disclosure indicator in iOS.
- Favorite star directly after the title (iOS: star at the bottom right of the icon tile with a
  cut-out corner; without tiles this looks pasted on in Android).
- Passes on the map: round tonal button with a dropdown menu (iOS: glass button with menu); number in a
  circle as in iOS, but only up to 9 (Material Symbols counter_1…9), above that as text.
- Do Not Disturb: start and end via the Material time picker in a dialog (iOS: DatePicker in the row).
- Event timestamps are read with `Instant.parse`, which also understands fractional seconds.
- Options: the favorite hint keeps the long-press wording (`robot_options_favoriteHint_android`), because
  Android has no swipe action for favorites.
- Manual control: control is stopped on ON_STOP (iOS: scene phase background) and when the screen leaves
  the composition (back, tab change); the session owns its coroutine scope so the final stop is still sent.
  Haptics via `HapticFeedbackType` (edge: GestureThresholdActivate, pad: VirtualKey); TalkBack offers the
  directions as custom actions (joystick) and click actions (pad), each a 600 ms impulse as in iOS.
- Current statistics are announced by TalkBack as one row ("title, value list").
- Hidden rooms: the filtered map is kept per map with `remember` at the call sites (iOS: a cache for the
  last map inside `hidingSegments`).
- Options without a connection: the message is a compact list row below the links (iOS: the
  ContentUnavailableView as the last section).

## Sync Procedure

1. Read `git -C ../kyklop-ios log --oneline <status>..HEAD` and the diff since the commit above.
2. Transfer the changes to the mirrored Android files (logic, UI).
3. For changes to `ValetudoQuirkText.swift`:
   `python3 tools/sync_quirk_text.py ../kyklop-ios/kyklop_app/Optionen/ValetudoQuirkText.swift`.
   Afterwards always run `python3 tools/sync_strings.py ../kyklop-ios/kyklop_app/Localizable.xcstrings`.
4. Adopt the visible version: enter `MARKETING_VERSION` from `kyklop.xcodeproj/project.pbxproj` as
   `versionName` in `app/build.gradle.kts`. `versionCode` stays independent and is only increased when
   an Android version is released. If a release `v<versionName>` already exists,
   append a digit for the next release (0.78.1).
5. Check `./gradlew assembleDebug testDebugUnitTest lintDebug`.
6. For UI changes, add previews and run `./gradlew updateDebugScreenshotTest --no-configuration-cache`,
   then review the images in `app/src/screenshotTestDebug/reference`.
7. Update the status above (iOS commit, version and build).
