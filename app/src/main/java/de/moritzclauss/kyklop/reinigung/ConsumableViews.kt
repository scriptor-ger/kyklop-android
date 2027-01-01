// Status card, robot overview, consumables and dock components.
// iOS counterpart: Reinigung/ConsumableViews.swift.

package de.moritzclauss.kyklop.reinigung

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.CompactActionButton
import de.moritzclauss.kyklop.main.DockComponent
import de.moritzclauss.kyklop.main.EmptyState
import de.moritzclauss.kyklop.main.KyklopScreen
import de.moritzclauss.kyklop.main.LabeledContent
import de.moritzclauss.kyklop.main.NavigationChevron
import de.moritzclauss.kyklop.main.OptionRow
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.RobotConsumable
import de.moritzclauss.kyklop.main.RobotStatistic
import de.moritzclauss.kyklop.main.SectionHeader
import de.moritzclauss.kyklop.main.ValetudoDisplayText
import de.moritzclauss.kyklop.main.ValetudoValueCategory
import de.moritzclauss.kyklop.main.andList
import de.moritzclauss.kyklop.main.asString
import de.moritzclauss.kyklop.main.consumableDescription
import de.moritzclauss.kyklop.main.consumableDurationText
import de.moritzclauss.kyklop.main.consumableImage
import de.moritzclauss.kyklop.main.consumableReplacementNote
import de.moritzclauss.kyklop.main.consumableTitle
import de.moritzclauss.kyklop.main.isAccessibilityFontScale
import de.moritzclauss.kyklop.main.percentage
import de.moritzclauss.kyklop.main.readableWidth
import de.moritzclauss.kyklop.ui.theme.LocalStatusColors
import de.moritzclauss.kyklop.ui.theme.StatusColors
import java.text.NumberFormat
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** List with pull to refresh at a readable width; shared frame of the detail screens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RefreshableList(
    onRefresh: suspend () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(),
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            scope.launch {
                isRefreshing = true
                onRefresh()
                isRefreshing = false
            }
        },
        modifier = modifier,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.readableWidth(), contentPadding = contentPadding, content = content)
        }
    }
}

/** List of the robot's consumables. */
@Composable
fun ConsumablesView(connection: RobotConnection, navigate: (CleaningRoute) -> Unit, onBack: () -> Unit) {
    LaunchedEffect(connection) { connection.refreshConsumables() }
    KyklopScreen(title = stringResource(R.string.consumables_title), onBack = onBack) { padding ->
        when {
            connection.isLoadingConsumables && connection.consumables.isEmpty() ->
                Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            connection.consumables.isEmpty() ->
                EmptyState(stringResource(R.string.consumables_empty_title), R.drawable.ic_build, Modifier.padding(padding))
            else -> RefreshableList(onRefresh = connection::refreshConsumables, modifier = Modifier.padding(padding)) {
                items(connection.consumables, key = { it.id }) { item ->
                    ConsumableRow(item) { navigate(CleaningRoute.ConsumableDetail(item.id)) }
                }
            }
        }
    }
}

/** A consumable with icon, name and remaining life. */
@Composable
fun ConsumableRow(consumable: RobotConsumable, onClick: () -> Unit) {
    val resources = LocalResources.current
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = {
            Icon(painterResource(consumableImage(consumable)), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        },
        supportingContent = { ConsumableProgressView(consumable.percentage, Modifier.padding(top = 8.dp)) },
    ) { Text(consumableTitle(resources, consumable), fontWeight = FontWeight.Medium) }
}

/** Remaining life as percentage and progress bar; consumables without a percentage show a hint. */
@Composable
fun ConsumableProgressView(percentage: Double?, modifier: Modifier = Modifier) {
    if (percentage == null) {
        Text(
            stringResource(R.string.consumables_runtime_unavailable),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier,
        )
        return
    }
    val label = stringResource(R.string.consumables_remainingLife_accessibilityLabel)
    val text = formatPercent(percentage)
    val colors = LocalStatusColors.current
    val color = when {
        percentage <= 0.1 -> colors.critical
        percentage <= 0.25 -> colors.warning
        else -> MaterialTheme.colorScheme.primary
    }
    Column(
        modifier.clearAndSetSemantics {
            contentDescription = label
            stateDescription = text
        },
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LinearProgressIndicator(progress = { percentage.toFloat() }, color = color, modifier = Modifier.fillMaxWidth())
    }
}

/** Percentage without decimals for the current locale. */
fun formatPercent(value: Double): String =
    NumberFormat.getPercentInstance().apply { maximumFractionDigits = 0 }.format(value)

/** Details of a consumable with the option to reset its counter after replacement. */
@Composable
fun ConsumableDetailView(connection: RobotConnection, consumableID: String, onBack: () -> Unit) {
    val consumable = connection.consumables.firstOrNull { it.id == consumableID }
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var showsResetConfirmation by remember { mutableStateOf(false) }

    KyklopScreen(title = stringResource(R.string.consumables_detail_title), onBack = onBack) { padding ->
        if (consumable == null) return@KyklopScreen
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.readableWidth()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Icon(
                            painterResource(consumableImage(consumable)),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp),
                        )
                        Text(consumableTitle(resources, consumable), style = MaterialTheme.typography.headlineSmall)
                        ConsumableProgressView(consumable.percentage, Modifier.fillMaxWidth())
                    }
                }
                val description = consumableDescription(resources, consumable)
                val replacementNote = consumableReplacementNote(resources, consumable)
                if (description != null || replacementNote != null) {
                    item { SectionHeader(stringResource(R.string.consumables_description_section)) }
                }
                description?.let {
                    item {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
                replacementNote?.let {
                    item {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
                item { SectionHeader(stringResource(R.string.consumables_details_section)) }
                item {
                    LabeledContent(
                        stringResource(R.string.consumables_remaining),
                        consumableDurationText(resources, consumable.remaining.value, consumable.remaining.unit),
                    )
                }
                consumable.maxValue?.let { maxValue ->
                    item {
                        LabeledContent(
                            stringResource(R.string.consumables_maximum),
                            consumableDurationText(resources, maxValue, consumable.remaining.unit),
                        )
                    }
                }
                item {
                    OutlinedButton(
                        onClick = { showsResetConfirmation = true },
                        enabled = connection.resettingConsumableID == null,
                        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    ) {
                        Text(stringResource(R.string.consumables_reset_action))
                    }
                }
            }
        }
    }

    if (showsResetConfirmation && consumable != null) {
        AlertDialog(
            onDismissRequest = { showsResetConfirmation = false },
            title = { Text(stringResource(R.string.consumables_reset_confirmation_title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showsResetConfirmation = false
                        scope.launch { connection.resetConsumable(consumable) }
                    },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.common_reset)) }
            },
            dismissButton = {
                TextButton(onClick = { showsResetConfirmation = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

/**
 * State of consumables and dock components. The meaning is always conveyed by text and symbol; color only
 * adds emphasis and only tints the symbol.
 */
private enum class StatusCondition(val warningPriority: Int) {
    Unavailable(0),
    Unknown(0),
    Okay(0),
    Advisory(1),
    Warning(2),
    Critical(3),
    ;

    /** Symbol tint for the state. */
    fun color(colors: StatusColors): Color = when (this) {
        Unavailable, Unknown -> colors.neutral
        Okay -> colors.okay
        Advisory, Warning -> colors.warning
        Critical -> colors.critical
    }

    @get:DrawableRes
    val icon: Int
        get() = when (this) {
            Unavailable, Unknown -> R.drawable.ic_help
            Okay -> R.drawable.ic_check_circle_fill1
            Advisory -> R.drawable.ic_info_fill1
            Warning -> R.drawable.ic_error_fill1
            Critical -> R.drawable.ic_warning_fill1
        }

    /** Short state text for overview rows; `null` if no data is available. */
    val title: Int?
        get() = when (this) {
            Unavailable -> null
            Unknown -> R.string.valetudo_common_unknown
            Okay -> R.string.status_condition_okay
            Advisory -> R.string.status_condition_advisory
            Warning -> R.string.status_condition_warning
            Critical -> R.string.status_condition_critical
        }

    companion object {
        /** State of a dock component value as reported by Valetudo. */
        fun fromDockComponentValue(value: String) = when (value.lowercase()) {
            "ok" -> Okay
            "empty" -> Warning
            "missing", "full" -> Critical
            "unknown" -> Unknown
            else -> Advisory
        }
    }
}

/** Combined state of all consumables, based on the one with the least remaining life. */
private fun consumableCondition(consumables: List<RobotConsumable>): StatusCondition {
    val minimum = consumables.mapNotNull { it.percentage }.minOrNull() ?: return StatusCondition.Unavailable
    return when {
        minimum <= 0.1 -> StatusCondition.Critical
        minimum < 0.25 -> StatusCondition.Warning
        else -> StatusCondition.Okay
    }
}

/** Combined state of all dock components: the most severe warning, otherwise unknown or okay. */
private fun stationCondition(components: List<DockComponent>?): StatusCondition {
    if (components.isNullOrEmpty()) return StatusCondition.Unavailable
    val conditions = components.map { StatusCondition.fromDockComponentValue(it.value) }
    val mostSevere = conditions.maxBy { it.warningPriority }
    if (mostSevere.warningPriority > 0) return mostSevere
    if (StatusCondition.Unknown in conditions) return StatusCondition.Unknown
    return StatusCondition.Okay
}

/** The most severe warning across consumables and dock, or `null` if everything is fine. */
private fun highestWarning(consumables: List<RobotConsumable>, dockComponents: List<DockComponent>?): StatusCondition? =
    listOf(consumableCondition(consumables), stationCondition(dockComponents))
        .maxBy { it.warningPriority }
        .takeIf { it.warningPriority > 0 }

/** State text with a colored symbol for the trailing edge of a row. */
@Composable
private fun StatusConditionLabel(condition: StatusCondition, title: String? = null) {
    val text = title ?: condition.title?.let { stringResource(it) } ?: return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.semantics(mergeDescendants = true) {},
    ) {
        Icon(painterResource(condition.icon), contentDescription = null, tint = condition.color(LocalStatusColors.current))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A dock component with its state. */
@Composable
private fun StationStatusRow(component: DockComponent) {
    val resources = LocalResources.current
    ListItem(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        trailingContent = {
            StatusConditionLabel(
                StatusCondition.fromDockComponentValue(component.value),
                ValetudoDisplayText.text(resources, component.value, ValetudoValueCategory.DockComponentValue),
            )
        },
    ) { Text(ValetudoDisplayText.text(resources, component.type, ValetudoValueCategory.DockComponentType)) }
}

private val MANUAL_STATION_ACTION_CAPABILITIES = setOf(
    "AutoEmptyDockManualTriggerCapability",
    "MopDockCleanManualTriggerCapability",
    "MopDockDryManualTriggerCapability",
)

/**
 * Robot details opened from the status card: dock actions, manual control, current cleanup statistics,
 * components and consumables.
 */
@Composable
fun RobotOverviewView(connection: RobotConnection, navigate: (CleaningRoute) -> Unit, onBack: () -> Unit) {
    val hasStationComponents = !connection.snapshot?.dockComponents.isNullOrEmpty()
    val hasManualStationActions = connection.controls.capabilities.any { it in MANUAL_STATION_ACTION_CAPABILITIES }
    val supportsConsumables = "ConsumableMonitoringCapability" in connection.controls.capabilities
    val manualControlKind = ManualControlSession.Kind.from(connection.controls.capabilities)
    val supportsCurrentStatistics = connection.isConnected && "CurrentStatisticsCapability" in connection.controls.capabilities
    val isBusy = connection.isRobotOperationActive
    // The count is left out: shown without a title it would be a bare number, and for a single cleanup it
    // carries no information.
    val currentStatistics = connection.currentStatistics?.filter { it.type != "count" }
        ?.takeIf { supportsCurrentStatistics && it.isNotEmpty() }
    LaunchedEffect(connection) { connection.refreshConsumables() }
    // While the robot is cleaning the values keep changing, so they are reloaded periodically; otherwise
    // loading once is enough.
    LaunchedEffect(connection, supportsCurrentStatistics, isBusy) {
        if (!supportsCurrentStatistics) return@LaunchedEffect
        do {
            connection.refreshCurrentStatistics()
            if (!connection.isRobotOperationActive) break
            delay(10.seconds)
        } while (true)
    }

    KyklopScreen(title = connection.robotTitle.asString(), onBack = onBack) { padding ->
        RefreshableList(
            onRefresh = {
                connection.refresh()
                connection.refreshConsumables()
                if (supportsCurrentStatistics) connection.refreshCurrentStatistics()
            },
            modifier = Modifier.padding(padding),
        ) {
            // Without a connection there are neither dock actions nor state data. Components are listed under
            // maintenance, so this section only appears with manual actions.
            if (connection.isConnected && hasManualStationActions) {
                item { SectionHeader(stringResource(R.string.dock_title)) }
                item { StationActions(connection) }
            }
            if (connection.isConnected && (manualControlKind != null || currentStatistics != null)) {
                item { SectionHeader(stringResource(R.string.robot_section)) }
                if (manualControlKind != null) {
                    // Not available while the robot is busy.
                    item {
                        OptionRow(
                            title = stringResource(R.string.manualControl_title),
                            icon = R.drawable.ic_gamepad,
                            subtitle = if (isBusy) stringResource(R.string.manualControl_unavailableWhileBusy) else null,
                            onClick = { navigate(CleaningRoute.ManualControl(manualControlKind)) },
                            enabled = !isBusy,
                            navigates = true,
                        )
                    }
                }
                if (currentStatistics != null) {
                    item { CurrentStatisticsRow(currentStatistics, isRunning = isBusy) }
                }
            }
            // Maintenance concerns both robot and dock, so it follows both sections.
            if (connection.isConnected && (supportsConsumables || hasStationComponents)) {
                item { SectionHeader(stringResource(R.string.robot_maintenance_section)) }
                if (supportsConsumables) {
                    item {
                        OptionRow(
                            title = stringResource(R.string.consumables_title),
                            icon = R.drawable.ic_build,
                            onClick = { navigate(CleaningRoute.Consumables) },
                            navigates = true,
                            trailing = { StatusConditionLabel(consumableCondition(connection.consumables)) },
                        )
                    }
                }
                if (hasStationComponents) {
                    item {
                        OptionRow(
                            title = stringResource(R.string.dock_components_navigation),
                            icon = R.drawable.ic_home_fill1,
                            onClick = { navigate(CleaningRoute.Station) },
                            navigates = true,
                            trailing = { StatusConditionLabel(stationCondition(connection.snapshot?.dockComponents)) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Statistics of the running or last cleanup side by side; their units make them distinguishable, and
 * TalkBack reads each value with its title.
 */
@Composable
private fun CurrentStatisticsRow(statistics: List<RobotStatistic>, isRunning: Boolean) {
    val resources = LocalResources.current
    val title = stringResource(if (isRunning) R.string.robot_currentStatistics_running else R.string.robot_currentStatistics_last)
    val spoken = andList(
        statistics.map { "${ValetudoDisplayText.statisticTitle(resources, it.type)} ${ValetudoDisplayText.statisticValue(it)}" },
    )
    OptionRow(
        title = title,
        icon = R.drawable.ic_timer,
        modifier = Modifier.clearAndSetSemantics { contentDescription = "$title, $spoken" },
        trailing = {
            Text(
                statistics.joinToString(" · ") { ValetudoDisplayText.statisticValue(it) },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}

/** Manual dock actions the robot supports. */
@Composable
private fun StationActions(connection: RobotConnection) {
    val capabilities = connection.controls.capabilities
    val dockStatus = connection.snapshot?.dockStatus?.lowercase() ?: "idle"
    val mopIsAttached = connection.snapshot?.mopAttached == true

    Column {
        if ("AutoEmptyDockManualTriggerCapability" in capabilities) {
            StationActionRow(
                title = stringResource(R.string.dock_empty),
                icon = R.drawable.ic_delete_sweep,
                actionIcon = R.drawable.ic_play_arrow_fill1,
                actionDescription = stringResource(R.string.dock_empty),
                enabled = !connection.isSendingCommand && dockStatus in listOf("idle", "pause") && connection.isDocked,
            ) {
                connection.perform("trigger", "AutoEmptyDockManualTriggerCapability")
                connection.commandErrorMessage == null
            }
        }
        if ("MopDockCleanManualTriggerCapability" in capabilities) {
            val isCleaning = dockStatus == "cleaning"
            StationActionRow(
                title = stringResource(R.string.dock_washMop),
                icon = R.drawable.ic_water_drop_fill1,
                actionIcon = if (isCleaning) R.drawable.ic_stop_fill1 else R.drawable.ic_play_arrow_fill1,
                actionDescription = stringResource(if (isCleaning) R.string.dock_washMop_stop else R.string.dock_washMop),
                enabled = !connection.isSendingCommand && dockStatus in listOf("idle", "cleaning", "pause") &&
                    connection.isDocked && mopIsAttached,
            ) {
                connection.perform(if (isCleaning) "stop" else "start", "MopDockCleanManualTriggerCapability")
                connection.commandErrorMessage == null
            }
        }
        if ("MopDockDryManualTriggerCapability" in capabilities) {
            val isDrying = dockStatus == "drying"
            StationActionRow(
                title = stringResource(R.string.dock_dryMop),
                icon = R.drawable.ic_heat,
                actionIcon = if (isDrying) R.drawable.ic_stop_fill1 else R.drawable.ic_play_arrow_fill1,
                actionDescription = stringResource(if (isDrying) R.string.dock_dryMop_stop else R.string.dock_dryMop),
                enabled = !connection.isSendingCommand && dockStatus in listOf("idle", "drying", "pause") &&
                    connection.isDocked && mopIsAttached,
            ) {
                connection.perform(if (isDrying) "stop" else "start", "MopDockDryManualTriggerCapability")
                connection.commandErrorMessage == null
            }
        }
    }
}

/** A manually triggerable dock action, such as emptying or mop cleaning. */
@Composable
private fun StationActionRow(
    title: String,
    @DrawableRes icon: Int,
    @DrawableRes actionIcon: Int,
    actionDescription: String,
    enabled: Boolean,
    action: suspend () -> Boolean,
) {
    OptionRow(
        title = title,
        icon = icon,
        trailing = { CompactActionButton(actionIcon, actionDescription, enabled, action) },
    )
}

/** States of all dock components. */
@Composable
fun StationView(connection: RobotConnection, onBack: () -> Unit) {
    KyklopScreen(title = stringResource(R.string.dock_components_section), onBack = onBack) { padding ->
        RefreshableList(onRefresh = connection::refresh, modifier = Modifier.padding(padding)) {
            val components = connection.snapshot?.dockComponents.orEmpty()
            items(components, key = { it.id }) { component ->
                StationStatusRow(component)
                HorizontalDivider()
            }
        }
    }
}

/**
 * Status summary at the top of the Cleaning tab: robot or dock activity, battery and the most important
 * maintenance warning.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RobotStatusCard(connection: RobotConnection, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    val colors = LocalStatusColors.current
    val snapshot = connection.snapshot
    val generalWarning = highestWarning(connection.consumables, snapshot?.dockComponents)
    val status = snapshot?.status ?: "unknown"

    val content: @Composable () -> Unit = {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(
                    painterResource(if (connection.isConnected) R.drawable.ic_check_circle_fill1 else R.drawable.ic_wifi_off),
                    contentDescription = null,
                    tint = if (connection.isConnected) colors.okay else colors.critical,
                    modifier = Modifier.size(32.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(connection.robotTitle.asString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        stringResource(if (connection.isConnected) R.string.connection_connected else R.string.connection_disconnected),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (onClick != null) NavigationChevron()
            }
            HorizontalDivider()
            val stacked = isAccessibilityFontScale()
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                maxItemsInEachRow = if (stacked) 1 else Int.MAX_VALUE,
                modifier = Modifier.fillMaxWidth(),
            ) {
                StatusLabel(formatPercent((snapshot?.batteryLevel ?: 0) / 100.0), batteryImage(snapshot?.batteryLevel ?: 0, snapshot?.batteryState))
                StatusLabel(statusTitle(resources, status, snapshot?.dockStatus), statusImage(status, snapshot?.dockStatus))
                if (!stacked) Spacer(Modifier.weight(1f))
                if (connection.isRefreshing) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else if (generalWarning != null) {
                    // Only the symbol, as in iOS; TalkBack reads "Attention required". Kept in the card's
                    // secondary color: severity is conveyed by the symbol shape here, color is reserved for the
                    // maintenance details.
                    Icon(
                        painterResource(generalWarning.icon),
                        contentDescription = stringResource(R.string.robot_attention),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    if (onClick != null) {
        Card(onClick = onClick, modifier = modifier.fillMaxWidth()) { content() }
    } else {
        Card(modifier = modifier.fillMaxWidth()) { content() }
    }
}

/** Small symbol with text, e.g. for battery level and dock state. */
@Composable
private fun StatusLabel(text: String, @DrawableRes icon: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Dock activity takes precedence over the robot status, since the robot is docked then. */
private fun statusTitle(resources: android.content.res.Resources, status: String, dockStatus: String?): String =
    when (dockStatus?.lowercase()) {
        "drying", "cleaning" -> ValetudoDisplayText.text(resources, dockStatus, ValetudoValueCategory.DockStatus)
        "emptying" -> resources.getString(R.string.home_status_emptying)
        "pause" -> resources.getString(R.string.dock_status_paused)
        "error" -> resources.getString(R.string.dock_status_error)
        else -> when (status.lowercase()) {
            "docked" -> resources.getString(R.string.robot_status_docked)
            "cleaning", "segment_cleaning", "zone_cleaning", "spot_cleaning" -> resources.getString(R.string.home_status_cleaning)
            "paused", "error" -> ValetudoDisplayText.text(resources, status, ValetudoValueCategory.RobotStatus)
            "returning" -> resources.getString(R.string.home_status_returning)
            "unknown" -> resources.getString(R.string.valetudo_common_unknown)
            else -> ValetudoDisplayText.text(resources, status, ValetudoValueCategory.RobotStatus)
        }
    }

/** Battery symbol for the charge level; a charging symbol while charging. */
@DrawableRes
private fun batteryImage(level: Int, state: String?): Int {
    if (state?.lowercase()?.contains("charg") == true) return R.drawable.ic_battery_charging_full
    return when {
        level >= 95 -> R.drawable.ic_battery_full
        level >= 65 -> R.drawable.ic_battery_6_bar
        level >= 35 -> R.drawable.ic_battery_4_bar
        level >= 5 -> R.drawable.ic_battery_2_bar
        else -> R.drawable.ic_battery_0_bar
    }
}

/** Symbol for the robot or dock activity. */
@DrawableRes
private fun statusImage(status: String, dockStatus: String?): Int = when (dockStatus?.lowercase()) {
    "drying" -> R.drawable.ic_heat
    "cleaning" -> R.drawable.ic_water_drop_fill1
    "emptying" -> R.drawable.ic_delete_sweep
    "pause" -> R.drawable.ic_pause_circle_fill1
    "error" -> R.drawable.ic_warning_fill1
    else -> when (status.lowercase()) {
        "cleaning", "segment_cleaning", "zone_cleaning", "spot_cleaning" -> R.drawable.ic_auto_awesome_fill1
        "paused" -> R.drawable.ic_pause_circle_fill1
        "returning", "docked" -> R.drawable.ic_home_fill1
        "error" -> R.drawable.ic_warning_fill1
        else -> R.drawable.ic_circle_fill1
    }
}
