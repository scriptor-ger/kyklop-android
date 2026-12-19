// Screen previews for screenshot tests on the JVM (without an emulator).
// Generate: ./gradlew updateDebugScreenshotTest
// Validate: ./gradlew validateDebugScreenshotTest

package de.moritzclauss.kyklop

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.android.tools.screenshot.PreviewTest
import de.moritzclauss.kyklop.main.AppDefaults
import de.moritzclauss.kyklop.main.ConsumableRemaining
import de.moritzclauss.kyklop.main.CredentialStore
import de.moritzclauss.kyklop.main.DockComponent
import de.moritzclauss.kyklop.main.LocalAppDefaults
import de.moritzclauss.kyklop.main.LocalRobotStore
import de.moritzclauss.kyklop.main.MainTab
import de.moritzclauss.kyklop.main.MainTabContent
import de.moritzclauss.kyklop.main.OnboardingView
import de.moritzclauss.kyklop.main.RobotConfiguration
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.RobotConsumable
import de.moritzclauss.kyklop.main.RobotControls
import de.moritzclauss.kyklop.main.RobotDefaultsKey
import de.moritzclauss.kyklop.main.RobotEvent
import de.moritzclauss.kyklop.main.RobotInfo
import de.moritzclauss.kyklop.main.RobotSnapshot
import de.moritzclauss.kyklop.main.RobotStatistic
import de.moritzclauss.kyklop.main.RobotStore
import de.moritzclauss.kyklop.main.SecretCipher
import de.moritzclauss.kyklop.main.SetupView
import de.moritzclauss.kyklop.karte.MapEditorView
import de.moritzclauss.kyklop.karte.MapSelectionMode
import de.moritzclauss.kyklop.karte.ValetudoMap
import de.moritzclauss.kyklop.karte.ValetudoMapStore
import de.moritzclauss.kyklop.main.MapCoordinate
import de.moritzclauss.kyklop.reinigung.ConsumableDetailView
import de.moritzclauss.kyklop.reinigung.ManualControlArea
import de.moritzclauss.kyklop.reinigung.ManualControlJoystick
import de.moritzclauss.kyklop.reinigung.ManualControlPad
import de.moritzclauss.kyklop.reinigung.ManualControlSession
import de.moritzclauss.kyklop.reinigung.ManualMovementCommand
import de.moritzclauss.kyklop.reinigung.NotificationsView
import de.moritzclauss.kyklop.reinigung.SelectionContent
import de.moritzclauss.kyklop.main.RobotTimer
import de.moritzclauss.kyklop.main.new
import de.moritzclauss.kyklop.routinen.TimerDetailView
import de.moritzclauss.kyklop.optionen.LegalNoticeView
import de.moritzclauss.kyklop.optionen.LicensesView
import de.moritzclauss.kyklop.optionen.ValetudoChangelogView
import de.moritzclauss.kyklop.optionen.PrivacyPolicyView
import de.moritzclauss.kyklop.optionen.RobotMapView
import de.moritzclauss.kyklop.optionen.RobotOptionCategory
import de.moritzclauss.kyklop.optionen.RobotOptionsView
import de.moritzclauss.kyklop.reinigung.RobotOverviewView
import de.moritzclauss.kyklop.ui.theme.KyklopTheme
import java.util.UUID

/** Stores passwords without encryption, because the Android Keystore is not available on the JVM. */
private object PlainCipher : SecretCipher {
    override fun encrypt(plain: ByteArray) = plain
    override fun decrypt(encrypted: ByteArray) = encrypted
}

/** Provides settings, robot store and a sample connection, like the running app. */
@Composable
private fun PreviewEnvironment(content: @Composable (RobotConnection) -> Unit) {
    val defaults = remember { AppDefaults.inMemory() }
    val store = remember { RobotStore(defaults, CredentialStore(AppDefaults.inMemory(), PlainCipher)) }
    val scope = rememberCoroutineScope()
    val connection = remember {
        RobotConnection(UUID(0, 1), RobotConfiguration("http://192.168.1.50", "", ""), defaults, scope).apply {
            setPreviewState(
                snapshot = RobotSnapshot(
                    batteryLevel = 82,
                    status = "docked",
                    statusFlag = null,
                    batteryState = "charging",
                    selectedPresets = mapOf("fan_speed" to "high", "water_grade" to "low", "operation_mode" to "vacuum"),
                    dockStatus = "idle",
                    dockComponents = listOf(DockComponent("water_tank_clean", "ok"), DockComponent("dust_bag", "full")),
                    mopAttached = true,
                ),
                controls = RobotControls(
                    capabilities = setOf(
                        "BasicControlCapability",
                        "MapSegmentationCapability",
                        "AutoEmptyDockManualTriggerCapability",
                        "HighResolutionManualControlCapability",
                        "CurrentStatisticsCapability",
                        "PendingMapChangeHandlingCapability",
                    ),
                    operationModes = listOf("vacuum", "mop", "vacuum_and_mop"),
                    fanSpeeds = listOf("low", "medium", "high", "max"),
                    waterGrades = listOf("low", "medium", "high"),
                ),
                consumables = listOf(
                    RobotConsumable("brush", "main", ConsumableRemaining(1200.0, "minutes"), 18000.0),
                    RobotConsumable("filter", "main", ConsumableRemaining(300.0, "minutes"), 9000.0),
                ),
                events = listOf(
                    RobotEvent(
                        id = "1", timestamp = "2026-11-18T10:00:00.000Z", kind = "DustBinFullValetudoEvent", processed = false,
                    ),
                    RobotEvent(
                        id = "2", timestamp = "2026-11-19T08:30:00.000Z", kind = "PendingMapChangeValetudoEvent", processed = false,
                    ),
                ),
                currentStatistics = listOf(
                    RobotStatistic("time", 2580.0),
                    RobotStatistic("area", 412000.0),
                    RobotStatistic("count", 1.0),
                ),
                robotInfo = RobotInfo("Dreame", "L10s Ultra"),
            )
        }
    }
    val navigationEventOwner = remember {
        object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
    }
    CompositionLocalProvider(
        LocalAppDefaults provides defaults,
        LocalRobotStore provides store,
        LocalNavigationEventDispatcherOwner provides navigationEventOwner,
    ) {
        KyklopTheme { content(connection) }
    }
}

@PreviewTest
@Preview(name = "Home", device = "spec:width=411dp,height=891dp")
@Preview(name = "Home_dark", device = "spec:width=411dp,height=891dp", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Home_largeFont", device = "spec:width=411dp,height=891dp", fontScale = 2f)
@Preview(name = "Home_tablet", device = "spec:width=1280dp,height=800dp,dpi=240")
@Composable
fun HomePreview() = PreviewEnvironment { connection ->
    MainTabContent(connection, MainTab.Cleaning, onSelectTab = {})
}

@PreviewTest
@Preview(name = "Overview", device = "spec:width=411dp,height=891dp")
@Composable
fun OverviewPreview() = PreviewEnvironment { RobotOverviewView(it, {}, {}) }

@PreviewTest
@Preview(name = "ConsumableDetail", device = "spec:width=411dp,height=891dp")
@Preview(name = "ConsumableDetail_dark_largeFont", device = "spec:width=411dp,height=891dp", uiMode = Configuration.UI_MODE_NIGHT_YES, fontScale = 2f)
@Composable
fun ConsumableDetailPreview() = PreviewEnvironment { connection ->
    ConsumableDetailView(connection, connection.consumables.first().id, {})
}

@PreviewTest
@Preview(name = "Notifications_dark", device = "spec:width=411dp,height=891dp", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun NotificationsPreview() = PreviewEnvironment { NotificationsView(it, {}) }

@PreviewTest
@Preview(name = "ManualControl_start", device = "spec:width=411dp,height=500dp")
@Composable
fun ManualControlStartPreview() = PreviewEnvironment { connection ->
    val session = remember { ManualControlSession(ManualControlSession.Kind.HighResolution, connection.configuration) }
    ManualControlArea(session, isConfirmed = false, onConfirm = {})
}

@PreviewTest
@Preview(name = "ManualControl_joystick", device = "spec:width=411dp,height=400dp")
@Preview(name = "ManualControl_joystick_dark", device = "spec:width=411dp,height=400dp", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ManualControlJoystickPreview() = PreviewEnvironment {
    Surface { Box(Modifier.fillMaxSize(), Alignment.Center) { ManualControlJoystick(enabled = true) {} } }
}

@PreviewTest
@Preview(name = "ManualControl_pad", device = "spec:width=411dp,height=400dp")
@Preview(name = "ManualControl_pad_dark", device = "spec:width=411dp,height=400dp", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ManualControlPadPreview() = PreviewEnvironment {
    Surface {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            ManualControlPad(
                supportedCommands = setOf(
                    ManualMovementCommand.Forward,
                    ManualMovementCommand.Backward,
                    ManualMovementCommand.RotateClockwise,
                ),
                enabled = true,
            ) {}
        }
    }
}

@PreviewTest
@Preview(name = "Onboarding", device = "spec:width=411dp,height=891dp")
@Preview(name = "Onboarding_largeFont", device = "spec:width=411dp,height=891dp", fontScale = 2f)
@Composable
fun OnboardingPreview() = PreviewEnvironment { OnboardingView {} }

@PreviewTest
@Preview(name = "Setup", device = "spec:width=411dp,height=891dp")
@Composable
fun SetupPreview() = PreviewEnvironment { SetupView(cancel = {}) {} }

/** Synthetic map as in the iOS preview (kitchen, hallway, bathroom, robot, charger, restricted zone). */
private fun previewMap(): ValetudoMap {
    val kitchen = (10 until 30).flatMap { listOf(10, it, 25) }
    val hallway = (30 until 40).flatMap { listOf(10, it, 60) }
    val bath = (10 until 30).flatMap { listOf(36, it, 34) }
    val wall = listOf(10, 9, 60) + (10 until 40).flatMap { listOf(9, it, 1, 70, it, 1) } + listOf(10, 40, 60)
    return ValetudoMap.decode(
        """
        {"size": {"x": 5000, "y": 5000}, "pixelSize": 5,
         "layers": [
          {"type": "segment", "compressedPixels": $kitchen, "metaData": {"segmentId": "1", "name": "Küche", "material": "tile"}},
          {"type": "segment", "compressedPixels": $hallway, "metaData": {"segmentId": "2", "name": "Flur"}},
          {"type": "segment", "compressedPixels": $bath, "metaData": {"segmentId": "3", "name": "Bad"}},
          {"type": "wall", "compressedPixels": $wall, "metaData": {}}],
         "entities": [
          {"__class": "PointMapEntity", "type": "robot_position", "points": [250, 175], "metaData": {"angle": 45}},
          {"__class": "PointMapEntity", "type": "charger_location", "points": [70, 70], "metaData": {"angle": 0}},
          {"__class": "PathMapEntity", "type": "path", "points": [70, 70, 100, 120, 160, 160, 250, 175]},
          {"__class": "PathMapEntity", "type": "predicted_path", "points": [250, 175, 300, 180]},
          {"__class": "PolygonMapEntity", "type": "no_go_area", "points": [200, 60, 260, 60, 260, 100, 200, 100]},
          {"__class": "LineMapEntity", "type": "virtual_wall", "points": [180, 50, 180, 145]},
          {"__class": "PointMapEntity", "type": "obstacle", "points": [120, 90], "metaData": {"label": "Socke"}}],
         "metaData": {"nonce": "preview"}}
        """,
    )
}

private val mapCapabilities = setOf(
    "MapSegmentationCapability", "ZoneCleaningCapability", "GoToLocationCapability",
    "MapSegmentRenameCapability", "MapSegmentEditCapability", "CombinedVirtualRestrictionsCapability",
)

/** Preview environment with a loaded map store for the map screens. */
@Composable
private fun MapPreviewEnvironment(content: @Composable (RobotConnection, ValetudoMapStore) -> Unit) = PreviewEnvironment { connection ->
    val store = remember {
        ValetudoMapStore(connection.configuration).apply { setPreviewMap(previewMap(), mapCapabilities) }
    }
    remember {
        connection.setPreviewState(
            snapshot = connection.snapshot,
            controls = RobotControls(mapCapabilities, emptyList(), emptyList(), emptyList(), maxSegmentIterations = 3, maxZoneIterations = 2),
        )
        connection.updateSegments(store.map!!)
    }
    content(connection, store)
}

@PreviewTest
@Preview(name = "Area_rooms", device = "spec:width=411dp,height=891dp")
@Preview(name = "Area_rooms_dark", device = "spec:width=411dp,height=891dp", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Area_landscape", device = "spec:width=891dp,height=411dp")
@Composable
fun AreaPreview() = MapPreviewEnvironment { connection, store ->
    remember {
        connection.selectedSegmentIDs = setOf("1")
        connection.cleaningIterations = 2
    }
    SelectionContent(connection, store, onBack = {}, onEdit = {})
}

@PreviewTest
@Preview(name = "Area_zone", device = "spec:width=411dp,height=891dp")
@Composable
fun AreaZonePreview() = MapPreviewEnvironment { connection, store ->
    remember {
        connection.cleaningSelectionMode = MapSelectionMode.Zone
        connection.selectedZoneStart = MapCoordinate(200.0, 70.0)
        connection.selectedZoneEnd = MapCoordinate(310.0, 130.0)
    }
    SelectionContent(connection, store, onBack = {}, onEdit = {})
}

@PreviewTest
@Preview(name = "Editor", device = "spec:width=411dp,height=891dp")
@Composable
fun EditorPreview() = MapPreviewEnvironment { connection, store -> MapEditorView(connection, store) {} }

/** Sample routines for the routine previews. */
private fun previewTimers() = listOf(
    RobotTimer.new().copy(id = "1", label = "Morgens", enabled = true, dow = listOf(1, 2, 3, 4, 5), hour = 7, minute = 30),
    RobotTimer.new().copy(id = "2", label = "Wochenende", enabled = true, dow = listOf(6, 0), hour = 10),
    RobotTimer.new().copy(id = "3", label = "Küche nach dem Essen"),
)

@PreviewTest
@Preview(name = "Routines", device = "spec:width=411dp,height=891dp")
@Preview(name = "Routines_dark_largeFont", device = "spec:width=411dp,height=891dp", uiMode = Configuration.UI_MODE_NIGHT_YES, fontScale = 1.6f)
@Composable
fun RoutinesPreview() = PreviewEnvironment { connection ->
    remember { connection.setPreviewTimers(previewTimers()) }
    MainTabContent(connection, MainTab.Routines, onSelectTab = {})
}

@PreviewTest
@Preview(name = "RoutineDetail", device = "spec:width=411dp,height=1300dp")
@Composable
fun RoutineDetailPreview() = PreviewEnvironment { connection ->
    val draft = previewTimers()[0].let { it.copy(action = it.action.copy(params = it.action.params.copy(fanSpeed = "high"))) }
    TimerDetailView(connection, draft, {}, isNew = false, onClose = {}, onOpenRooms = {})
}

@PreviewTest
@Preview(name = "Options", device = "spec:width=411dp,height=891dp")
@Preview(name = "Options_dark", device = "spec:width=411dp,height=891dp", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun OptionsPreview() = PreviewEnvironment { connection ->
    remember {
        connection.setPreviewState(
            snapshot = connection.snapshot,
            controls = RobotControls(
                setOf("KeyLockCapability", "CarpetModeControlCapability", "CleanRouteControlCapability", "SpeakerVolumeControlCapability"),
                emptyList(), emptyList(), emptyList(),
            ),
            robotInfo = RobotInfo("Dreame", "L10s Ultra"),
        )
    }
    MainTabContent(connection, MainTab.Options, onSelectTab = {})
}

@PreviewTest
@Preview(name = "OptionsCategory", device = "spec:width=411dp,height=891dp")
@Preview(name = "OptionsCategory_dark", device = "spec:width=411dp,height=891dp", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun OptionsCategoryPreview() = PreviewEnvironment { connection ->
    val defaults = LocalAppDefaults.current
    remember {
        // One favorite so the star badge is visible.
        defaults.setString(RobotStore.SELECTED_ROBOT_ID_KEY, connection.robotID.toString())
        defaults.setString(RobotDefaultsKey.FavoriteRobotOptions.key(connection.robotID), "CarpetModeControlCapability")
        connection.setPreviewState(
            snapshot = connection.snapshot,
            controls = RobotControls(
                setOf("CarpetModeControlCapability", "CleanRouteControlCapability", "MopTwistControlCapability"),
                emptyList(), emptyList(), emptyList(),
            ),
        )
    }
    RobotOptionsView(connection, RobotOptionCategory.Behavior, onOpenDetail = {}, onBack = {})
}

@PreviewTest
@Preview(name = "MapSettings", device = "spec:width=411dp,height=891dp")
@Composable
fun MapSettingsPreview() = PreviewEnvironment { connection ->
    remember {
        connection.setPreviewState(
            snapshot = connection.snapshot,
            controls = RobotControls(setOf("MappingPassCapability", "MapResetCapability"), emptyList(), emptyList(), emptyList()),
        )
    }
    RobotMapView(connection) {}
}

@PreviewTest
@Preview(name = "Privacy", device = "spec:width=411dp,height=1400dp")
@Composable
fun PrivacyPreview() = PreviewEnvironment { PrivacyPolicyView {} }

@PreviewTest
@Preview(name = "LegalNotice", device = "spec:width=411dp,height=891dp")
@Composable
fun LegalNoticePreview() = PreviewEnvironment { LegalNoticeView {} }

@PreviewTest
@Preview(name = "Licenses", device = "spec:width=411dp,height=891dp")
@Composable
fun LicensesPreview() = PreviewEnvironment { LicensesView(onOpenLicense = {}, onBack = {}) }

@PreviewTest
@Preview(name = "Changelog", device = "spec:width=411dp,height=891dp")
@Composable
fun ChangelogPreview() = PreviewEnvironment {
    ValetudoChangelogView(
        changelog = """
            # Valetudo 2026.12.0
            Ein **großes** Update mit _neuen_ Funktionen.
            ## Neu
            - Unterstützung für `Dreame X50`
            - Details siehe [Dokumentation](https://valetudo.cloud)
              - eingerückter Unterpunkt
            ## Behoben
            * Karte lädt schneller
        """.trimIndent(),
        onBack = {},
    )
}
