// Root page of the Cleaning tab with status, cleaning options, area, controls and dock state.
// iOS counterpart: Reinigung/HomeView.swift.

package de.moritzclauss.kyklop.reinigung

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.KyklopNavDisplay
import de.moritzclauss.kyklop.karte.MapSelectionMode
import de.moritzclauss.kyklop.main.ConnectionUnavailableView
import de.moritzclauss.kyklop.main.KyklopScreen
import de.moritzclauss.kyklop.main.OptionRow
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.RobotDefaultsKey
import de.moritzclauss.kyklop.main.RobotSwitcherMenu
import de.moritzclauss.kyklop.main.SectionHeader
import de.moritzclauss.kyklop.main.CompactActionButton
import de.moritzclauss.kyklop.main.isAccessibilityFontScale
import de.moritzclauss.kyklop.main.readableWidth
import de.moritzclauss.kyklop.main.rememberStoredIDSet
import de.moritzclauss.kyklop.main.stationStatusImage
import de.moritzclauss.kyklop.main.stationStatusTitle
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** Destinations in the Cleaning tab. */
@Serializable
sealed interface CleaningRoute : NavKey {
    @Serializable data object Home : CleaningRoute
    @Serializable data object Overview : CleaningRoute
    @Serializable data object Consumables : CleaningRoute
    @Serializable data class ConsumableDetail(val id: String) : CleaningRoute
    @Serializable data object Station : CleaningRoute
    @Serializable data object Area : CleaningRoute
    @Serializable data object Notifications : CleaningRoute
    @Serializable data class ManualControl(val kind: ManualControlSession.Kind) : CleaningRoute
}

/**
 * Root page of the Cleaning tab and its navigation stack. Which control buttons appear depends on the status
 * Valetudo reports.
 */
@Composable
fun HomeView(connection: RobotConnection) {
    val backStack = rememberNavBackStack(CleaningRoute.Home)
    val back: () -> Unit = { if (backStack.size > 1) backStack.removeLastOrNull() }
    val navigate: (CleaningRoute) -> Unit = { backStack.add(it) }
    KyklopNavDisplay(
        backStack = backStack,
        onBack = back,
        entryProvider = entryProvider {
            entry<CleaningRoute.Home> { HomeScreen(connection, navigate) }
            entry<CleaningRoute.Overview> { RobotOverviewView(connection, navigate, back) }
            entry<CleaningRoute.Consumables> { ConsumablesView(connection, navigate, back) }
            entry<CleaningRoute.ConsumableDetail> { ConsumableDetailView(connection, it.id, back) }
            entry<CleaningRoute.Station> { StationView(connection, back) }
            entry<CleaningRoute.Area> { HomeRoomSelectionView(connection, back) }
            // A sheet in iOS; a separate screen with a back arrow on Android.
            entry<CleaningRoute.Notifications> { NotificationsView(connection, back) }
            entry<CleaningRoute.ManualControl> { ManualControlView(connection, it.kind, back) }
        },
    )
}

/** Content of the root page: status card, options, area, controls and dock state. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(connection: RobotConnection, navigate: (CleaningRoute) -> Unit) {
    val readEventKeys = rememberStoredIDSet(RobotDefaultsKey.ReadEvents)
    val dismissedEventKeys = rememberStoredIDSet(RobotDefaultsKey.DismissedEvents)
    val hasNotifications = connection.events.any { it.id !in readEventKeys.value && it.id !in dismissedEventKeys.value }
    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }

    LaunchedEffect(connection) { connection.refreshEvents() }
    // On first launch the capabilities are not cached yet; once they are loaded, consumables are fetched as
    // well.
    val supportsConsumables = "ConsumableMonitoringCapability" in connection.controls.capabilities
    LaunchedEffect(connection, supportsConsumables) { connection.refreshConsumables() }

    KyklopScreen(
        title = stringResource(R.string.cleaning_title),
        actions = {
            IconButton(onClick = { navigate(CleaningRoute.Notifications) }) {
                Icon(
                    painterResource(if (hasNotifications) R.drawable.ic_notifications_unread else R.drawable.ic_notifications),
                    contentDescription = stringResource(R.string.notifications_title),
                )
            }
            RobotSwitcherMenu(connection)
        },
    ) { padding ->
        val errorMessage = connection.errorMessage
        if (errorMessage != null) {
            ConnectionUnavailableView(errorMessage, Modifier.padding(padding)) { connection.refresh() }
            return@KyklopScreen
        }
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                scope.launch {
                    isRefreshing = true
                    connection.refresh()
                    isRefreshing = false
                    connection.refreshEvents()
                }
            },
            modifier = Modifier.padding(padding),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(Modifier.readableWidth(), contentPadding = PaddingValues(bottom = 16.dp)) {
                    item {
                        RobotStatusCard(
                            connection,
                            // Without a connection the detail view has nothing to show, so there is no link.
                            onClick = if (connection.isConnected) ({ navigate(CleaningRoute.Overview) }) else null,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    item { CleaningOptions(connection) }
                    item { AreaRow(connection) { navigate(CleaningRoute.Area) } }
                    item { CleaningActions(connection) }
                    item { ContextualStationStatus(connection) }
                }
            }
        }
    }
}

/** Pickers for mode, fan speed and water amount; only presets the robot supports appear. */
@Composable
private fun CleaningOptions(connection: RobotConnection) {
    val presets = connection.snapshot?.selectedPresets
    if (connection.controls.operationModes.isEmpty() && connection.controls.fanSpeeds.isEmpty() &&
        connection.controls.waterGrades.isEmpty()
    ) {
        return
    }
    SectionHeader(stringResource(R.string.cleaning_options_title))
    PresetPicker(
        title = stringResource(R.string.cleaning_operationMode),
        icon = R.drawable.ic_tune,
        options = connection.controls.operationModes,
        selection = presets?.get("operation_mode"),
    ) { connection.selectPreset(it, "OperationModeControlCapability") }
    PresetPicker(
        title = stringResource(R.string.cleaning_fanSpeed),
        icon = R.drawable.ic_mode_fan_fill1,
        options = connection.controls.fanSpeeds,
        selection = presets?.get("fan_speed"),
    ) { connection.selectPreset(it, "FanSpeedControlCapability") }
    PresetPicker(
        title = stringResource(R.string.cleaning_waterLevel),
        icon = R.drawable.ic_water_drop_fill1,
        options = connection.controls.waterGrades,
        selection = presets?.get("water_grade"),
    ) { connection.selectPreset(it, "WaterUsageControlCapability") }
}

/** Row that opens the area screen and summarizes the selection. */
@Composable
private fun AreaRow(connection: RobotConnection, onClick: () -> Unit) {
    val mode = connection.cleaningSelectionMode
    val areaSummary = when (mode) {
        MapSelectionMode.Rooms ->
            if (connection.selectedSegmentIDs.isEmpty()) {
                stringResource(R.string.rooms_all)
            } else {
                pluralStringResource(R.plurals.rooms_selectedCount, connection.selectedSegmentIDs.size, connection.selectedSegmentIDs.size)
            }
        MapSelectionMode.Zone ->
            stringResource(if (connection.selectedZoneStart == null) R.string.cleaning_zone_none else R.string.cleaning_zone)
        MapSelectionMode.Point ->
            stringResource(if (connection.selectedTarget == null) R.string.cleaning_target_none else R.string.cleaning_target)
    }
    // Area and, from two passes on, their count, e.g. "3 Rooms · 2×".
    val iterations = connection.cleaningIterations(mode)
    val hasArea = mode != MapSelectionMode.Zone || connection.selectedZoneStart != null
    val summary = if (iterations > 1 && hasArea) {
        stringResource(R.string.cleaning_area_summaryWithIterations, areaSummary, cleaningIterationsTitle(iterations))
    } else {
        areaSummary
    }
    OptionRow(
        title = stringResource(R.string.cleaning_area_title),
        icon = R.drawable.ic_grid_view_fill1,
        onClick = onClick,
        navigates = true,
        trailing = { Text(summary, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        modifier = Modifier.padding(top = 8.dp),
    )
}

/** Start, pause, stop and return to dock, depending on the robot status. */
@Composable
private fun CleaningActions(connection: RobotConnection) {
    val scope = rememberCoroutineScope()
    var isStartingCleaning by remember { mutableStateOf(false) }
    val robotStatus = connection.snapshot?.status?.lowercase() ?: "unknown"
    val isResumable = connection.snapshot?.statusFlag?.lowercase() == "resumable"
    val canStart = robotStatus in listOf("idle", "docked", "paused", "error")
    val canPause = connection.isRobotOperationActive
    val canStop = robotStatus != "unknown" && (isResumable || (robotStatus != "idle" && robotStatus != "docked"))
    val canReturnToDock = robotStatus in listOf("idle", "error", "paused")
    /** After a pause or error, the start button resumes the current cleaning. */
    val resumes = isResumable || robotStatus in listOf("paused", "error")

    val startTitle = when {
        isStartingCleaning -> stringResource(R.string.cleaning_starting)
        resumes -> stringResource(R.string.cleaning_resume)
        else -> stringResource(R.string.cleaning_start)
    }

    BoxWithConstraints(Modifier.padding(16.dp)) {
        // Text only if Start is the only button and starts a new cleaning. Like ViewThatFits in iOS: if space
        // runs out, Start only shows its symbol.
        val showsStartTitle = !resumes && !canPause && !canStop && !canReturnToDock &&
            maxWidth >= 320.dp && !isAccessibilityFontScale()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (canStart) {
                Button(
                    onClick = {
                        scope.launch {
                            isStartingCleaning = true
                            if (resumes) {
                                connection.perform("start", "BasicControlCapability")
                            } else {
                                connection.startConfiguredCleaning()
                            }
                            isStartingCleaning = false
                        }
                    },
                    enabled = !connection.isSendingCommand && !isStartingCleaning,
                    modifier = Modifier
                        .weight(if (showsStartTitle) 2f else 1f)
                        .heightIn(min = 56.dp)
                        .semantics { contentDescription = startTitle },
                ) {
                    if (isStartingCleaning) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(painterResource(R.drawable.ic_play_arrow_fill1), contentDescription = null)
                    }
                    if (showsStartTitle) {
                        Text(startTitle, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
            if (canPause) {
                ActionButton(connection, stringResource(R.string.cleaning_pause), R.drawable.ic_pause_fill1, "pause")
            } else if (canStop) {
                ActionButton(connection, stringResource(R.string.cleaning_stop), R.drawable.ic_stop_fill1, "stop")
            }
            if (canPause && canStop) {
                ActionButton(connection, stringResource(R.string.cleaning_stop), R.drawable.ic_stop_fill1, "stop")
            }
            if (canReturnToDock) {
                ActionButton(connection, stringResource(R.string.cleaning_returnToDock), R.drawable.ic_home_fill1, "home")
            }
        }
    }
}

/**
 * Icon-only control button that sends a basic control action; the title serves as its accessibility label.
 */
@Composable
private fun androidx.compose.foundation.layout.RowScope.ActionButton(
    connection: RobotConnection,
    title: String,
    @DrawableRes icon: Int,
    action: String,
) {
    val scope = rememberCoroutineScope()
    FilledTonalButton(
        onClick = { scope.launch { connection.perform(action, "BasicControlCapability") } },
        enabled = !connection.isSendingCommand,
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 56.dp)
            .semantics { contentDescription = title },
    ) {
        Icon(painterResource(icon), contentDescription = null)
    }
}

/**
 * Dock section shown while the dock itself is busy and the robot is not; offers a stop action for mop washing
 * and drying.
 */
@Composable
private fun ContextualStationStatus(connection: RobotConnection) {
    val dockStatus = connection.snapshot?.dockStatus?.lowercase() ?: "idle"
    val shows = !connection.isRobotOperationActive && dockStatus in listOf("cleaning", "drying", "emptying", "pause", "error")
    if (!shows) return
    val resources = LocalResources.current
    SectionHeader(stringResource(R.string.dock_title))
    OptionRow(
        title = stationStatusTitle(resources, dockStatus),
        icon = stationStatusImage(dockStatus),
        trailing = {
            val capability = when (dockStatus) {
                "cleaning" -> "MopDockCleanManualTriggerCapability"
                "drying" -> "MopDockDryManualTriggerCapability"
                else -> null
            }
            if (capability != null && capability in connection.controls.capabilities) {
                CompactActionButton(
                    icon = R.drawable.ic_stop_fill1,
                    contentDescription = stringResource(R.string.cleaning_stop),
                    enabled = !connection.isSendingCommand,
                ) {
                    connection.perform("stop", capability)
                    connection.commandErrorMessage == null
                }
            }
        },
    )
}
