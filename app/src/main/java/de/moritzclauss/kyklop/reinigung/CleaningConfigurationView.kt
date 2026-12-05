// Area screen and selection building blocks for configuring a cleaning.
// iOS counterpart: Reinigung/CleaningConfigurationView.swift.

package de.moritzclauss.kyklop.reinigung

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.DeleteIconButton
import de.moritzclauss.kyklop.karte.MapControlButton
import de.moritzclauss.kyklop.karte.MapEditorView
import de.moritzclauss.kyklop.karte.MapInsets
import de.moritzclauss.kyklop.karte.rememberMapPalette
import de.moritzclauss.kyklop.karte.MapScene
import de.moritzclauss.kyklop.karte.MapSceneView
import de.moritzclauss.kyklop.karte.MapSelectionMode
import de.moritzclauss.kyklop.karte.ObstacleDetailView
import de.moritzclauss.kyklop.karte.ValetudoMap
import de.moritzclauss.kyklop.karte.ValetudoMapStore
import de.moritzclauss.kyklop.main.ConnectionUnavailableView
import de.moritzclauss.kyklop.main.EmptyState
import de.moritzclauss.kyklop.main.KyklopScreen
import de.moritzclauss.kyklop.main.MapCoordinate
import de.moritzclauss.kyklop.main.MenuOptionRow
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.presetDisplayText
import de.moritzclauss.kyklop.main.toggled
import java.text.Collator
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.launch

/** Maximum fraction of the height given to the panel below the map in portrait. */
const val MAP_PANEL_MAX_HEIGHT_FRACTION = 0.5f

/** Room with a readable name for selection and accessibility. */
data class AccessibleRoom(val id: String, val name: String)

/**
 * Area screen: full-screen map in selection mode. Rooms, zone or target are chosen directly on the map; the
 * selection lives in the connection state, is applied immediately and started from the Cleaning tab. Edit
 * switches the same map to editing mode ([MapEditorView]); the cleaning selection is kept.
 */
@Composable
fun HomeRoomSelectionView(connection: RobotConnection, onBack: () -> Unit) {
    val store = remember(connection) { ValetudoMapStore(connection.configuration) { connection.updateSegments(it) } }
    var isEditing by remember { mutableStateOf(false) }
    LaunchedEffect(store) { store.start() }

    if (isEditing && store.map != null) {
        MapEditorView(connection, store) { isEditing = false }
    } else {
        SelectionContent(connection, store, onBack, onEdit = { isEditing = true })
    }
}

/** Content of the area screen for a loaded map store; also used by previews. */
@Composable
internal fun SelectionContent(connection: RobotConnection, store: ValetudoMapStore, onBack: () -> Unit, onEdit: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val resources = LocalResources.current
    var selectedObstacle by remember { mutableStateOf<MapScene.Obstacle?>(null) }
    val mode = connection.cleaningSelectionMode
    val capabilities = connection.controls.capabilities
    /** Individual rooms can only be cleaned with room segmentation. */
    val supportsRoomSelection = "MapSegmentationCapability" in capabilities
    // Rooms is always available: without a selection, the mode means "All Rooms" and starts a full cleaning,
    // which also works without room segmentation.
    val availableModes = buildList {
        add(MapSelectionMode.Rooms)
        if ("ZoneCleaningCapability" in capabilities) add(MapSelectionMode.Zone)
        if ("GoToLocationCapability" in capabilities) add(MapSelectionMode.Point)
    }

    /** Adds a room to the selection or removes it. */
    fun toggleRoom(id: String) {
        if (mode != MapSelectionMode.Rooms || !supportsRoomSelection) return
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        connection.selectedSegmentIDs = connection.selectedSegmentIDs.toggled(id)
    }

    KyklopScreen(
        title = stringResource(R.string.cleaning_area_title),
        onBack = onBack,
        actions = {
            // Edit is always present (only disabled while no map is loaded) so it does not appear late in the
            // bar.
            IconButton(onClick = onEdit, enabled = store.map != null) {
                Icon(painterResource(R.drawable.ic_edit), contentDescription = stringResource(R.string.common_edit))
            }
        },
    ) { padding ->
        val map = store.map
        val errorMessage = store.errorMessage
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .background(rememberMapPalette().background),
        ) {
            when {
                map != null -> {
                    val visibleMap = remember(map, connection.hiddenSegmentIDs) { map.hidingSegments(connection.hiddenSegmentIDs) }
                    val visibleRooms = rooms(visibleMap) { resources.getString(R.string.rooms_unnamed, it) }
                    MapWithPanel(
                        header = if (availableModes.size > 1) ({ ModePicker(connection, availableModes) }) else null,
                        map = { insets ->
                            MapSceneView(
                                map = visibleMap,
                                // An empty selection means "All Rooms"; all visible rooms then appear
                                // selected.
                                selectedSegmentIDs = when {
                                    mode != MapSelectionMode.Rooms -> emptySet()
                                    connection.selectedSegmentIDs.isEmpty() -> visibleRooms.map { it.id }.toSet()
                                    else -> connection.selectedSegmentIDs
                                },
                                segmentSymbols = connection.segmentSymbols,
                                mode = mode,
                                zone = zoneRect(connection, map.pixelSize),
                                onZoneChange = { setZone(connection, it, map.pixelSize) },
                                target = targetPoint(connection, map.pixelSize),
                                onTargetChange = { setTarget(connection, it, map.pixelSize) },
                                onSegmentTapped = ::toggleRoom,
                                onObstacleTapped = { selectedObstacle = it },
                                fitInsets = insets,
                                endControl = {
                                    val maximum = connection.maxCleaningIterations(mode)
                                    if (maximum >= 2) {
                                        CleaningIterationsMenu(
                                            selection = connection.cleaningIterations(mode),
                                            maximum = maximum,
                                            onSelect = { connection.cleaningIterations = it },
                                        )
                                    } else {
                                        // Keeps the height even without a selection so the map does not jump
                                        // when switching modes: the space of a round icon button including
                                        // its minimum touch target.
                                        Spacer(Modifier.size(48.dp))
                                    }
                                },
                            )
                        },
                        panel = { SelectionPanel(connection, mode, if (supportsRoomSelection) visibleRooms else emptyList(), map) },
                    )
                }
                store.isLoading -> Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.map_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                errorMessage != null -> ConnectionUnavailableView(errorMessage)
                else -> EmptyState(stringResource(R.string.map_unavailable_title), R.drawable.ic_map)
            }
        }
    }

    selectedObstacle?.let { obstacle ->
        ObstacleDetailView(
            obstacle = obstacle,
            configuration = connection.configuration,
            supportsImages = "ObstacleImagesCapability" in store.capabilities,
            onDismiss = { selectedObstacle = null },
        )
    }
}

/** Segmented buttons for rooms, zone and target; only supported modes are offered. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModePicker(connection: RobotConnection, modes: List<MapSelectionMode>) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
        modes.forEachIndexed { index, option ->
            SegmentedButton(
                selected = connection.cleaningSelectionMode == option,
                onClick = { connection.cleaningSelectionMode = option },
                shape = SegmentedButtonDefaults.itemShape(index, modes.size),
            ) { Text(stringResource(option.title)) }
        }
    }
}

/** Panel below the map with the room chips or the zone or target status. */
@Composable
private fun SelectionPanel(connection: RobotConnection, mode: MapSelectionMode, rooms: List<AccessibleRoom>, map: ValetudoMap) {
    MapPanel {
        when (mode) {
            MapSelectionMode.Rooms -> RoomChips(connection, rooms)
            MapSelectionMode.Zone -> {
                val start = connection.selectedZoneStart
                val end = connection.selectedZoneEnd
                StatusRow(
                    text = if (start == null || end == null) {
                        stringResource(R.string.map_zone_hint)
                    } else {
                        stringResource(R.string.map_zone_size, meters(abs(end.x - start.x)), meters(abs(end.y - start.y)))
                    },
                    isHint = start == null,
                    clear = if (start == null) {
                        null
                    } else {
                        {
                            connection.selectedZoneStart = null
                            connection.selectedZoneEnd = null
                        }
                    },
                )
            }
            MapSelectionMode.Point -> StatusRow(
                text = stringResource(if (connection.selectedTarget == null) R.string.map_target_hint else R.string.map_target_set),
                isHint = connection.selectedTarget == null,
                clear = if (connection.selectedTarget == null) null else ({ connection.selectedTarget = null }),
            )
        }
    }
}

/** Room chips sorted alphabetically, starting with "All Rooms". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomChips(connection: RobotConnection, rooms: List<AccessibleRoom>) {
    val collator = remember { Collator.getInstance() }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RoomChip(stringResource(R.string.rooms_all), connection.selectedSegmentIDs.isEmpty(), R.drawable.ic_home_fill1) {
            connection.selectedSegmentIDs = emptySet()
        }
        rooms.sortedWith { first, second -> collator.compare(first.name, second.name) }.forEach { room ->
            RoomChip(room.name, room.id in connection.selectedSegmentIDs) {
                connection.selectedSegmentIDs = connection.selectedSegmentIDs.toggled(room.id)
            }
        }
    }
}

/** Filter chip for a room, optionally with an icon. */
@Composable
private fun RoomChip(title: String, isSelected: Boolean, @DrawableRes icon: Int? = null, onClick: () -> Unit) {
    FilterChip(
        selected = isSelected,
        onClick = onClick,
        label = { Text(title) },
        leadingIcon = icon?.let {
            { Icon(painterResource(it), contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        },
    )
}

/** Status line of the panel with an optional clear button. */
@Composable
private fun StatusRow(text: String, isHint: Boolean, clear: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isHint) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (clear != null) {
            DeleteIconButton(onClick = clear)
        }
    }
}

/** Length in meters with one decimal for the zone size. */
private fun meters(centimeters: Double): String =
    NumberFormat.getNumberInstance().apply {
        minimumFractionDigits = 1
        maximumFractionDigits = 1
    }.format(centimeters / 100) + " m"

/** Rooms of the map with readable names; unnamed rooms get a numbered fallback. */
private fun rooms(map: ValetudoMap, unnamed: (String) -> String): List<AccessibleRoom> = map.layers.mapNotNull { layer ->
    val id = layer.metaData.segmentId
    if (layer.type == "segment" && id != null) AccessibleRoom(id, layer.metaData.name ?: unnamed(id)) else null
}

// The map works in map pixels, Valetudo in centimeters.

private fun scaleOf(pixelSize: Double) = if (pixelSize > 0) pixelSize else 5.0

/** Selected zone in map pixels. */
private fun zoneRect(connection: RobotConnection, pixelSize: Double): Rect? {
    val start = connection.selectedZoneStart ?: return null
    val end = connection.selectedZoneEnd ?: return null
    val scale = scaleOf(pixelSize)
    return Rect(
        (minOf(start.x, end.x) / scale).toFloat(),
        (minOf(start.y, end.y) / scale).toFloat(),
        (maxOf(start.x, end.x) / scale).toFloat(),
        (maxOf(start.y, end.y) / scale).toFloat(),
    )
}

/** Stores a zone given in map pixels as Valetudo coordinates. */
private fun setZone(connection: RobotConnection, rect: Rect?, pixelSize: Double) {
    if (rect == null) {
        connection.selectedZoneStart = null
        connection.selectedZoneEnd = null
        return
    }
    val scale = scaleOf(pixelSize)
    connection.selectedZoneStart = MapCoordinate((rect.left * scale).roundToLong().toDouble(), (rect.top * scale).roundToLong().toDouble())
    connection.selectedZoneEnd = MapCoordinate((rect.right * scale).roundToLong().toDouble(), (rect.bottom * scale).roundToLong().toDouble())
}

/** Selected target in map pixels. */
private fun targetPoint(connection: RobotConnection, pixelSize: Double): Offset? {
    val target = connection.selectedTarget ?: return null
    val scale = scaleOf(pixelSize)
    return Offset((target.x / scale).toFloat(), (target.y / scale).toFloat())
}

/** Stores a target given in map pixels as Valetudo coordinates. */
private fun setTarget(connection: RobotConnection, point: Offset?, pixelSize: Double) {
    val scale = scaleOf(pixelSize)
    connection.selectedTarget = point?.let { MapCoordinate((it.x * scale).roundToLong().toDouble(), (it.y * scale).roundToLong().toDouble()) }
}

/**
 * Pass selection as a button on the map (iOS: glass button with menu). The symbol shows the number in a
 * circle so a single pass does not look like "repeat".
 */
@Composable
fun CleaningIterationsMenu(selection: Int, maximum: Int, onSelect: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val title = stringResource(R.string.cleaning_iterations)
    val value = cleaningIterationsTitle(selection)
    Box {
        MapControlButton(
            onClick = { expanded = true },
            modifier = Modifier.semantics {
                contentDescription = title
                stateDescription = value
            },
        ) {
            val icon = iterationsIcon(selection)
            if (icon != null) Icon(painterResource(icon), contentDescription = null) else Text(value)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            Text(
                title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            // Highest number at the top, as in iOS: the menu opens above the button at the bottom of the map.
            for (count in maxOf(maximum, 1) downTo 1) {
                val isSelected = count == selection
                DropdownMenuItem(
                    text = { Text(cleaningIterationsTitle(count)) },
                    trailingIcon = if (isSelected) ({ Icon(painterResource(R.drawable.ic_check), contentDescription = null) }) else null,
                    onClick = {
                        expanded = false
                        onSelect(count)
                    },
                    modifier = Modifier.semantics { selected = isSelected },
                )
            }
        }
    }
}

/** Material Symbols only offer circled digits up to 9; above that, the number is shown as text. */
@DrawableRes
private fun iterationsIcon(count: Int): Int? = when (count) {
    1 -> R.drawable.ic_counter_1
    2 -> R.drawable.ic_counter_2
    3 -> R.drawable.ic_counter_3
    4 -> R.drawable.ic_counter_4
    5 -> R.drawable.ic_counter_5
    6 -> R.drawable.ic_counter_6
    7 -> R.drawable.ic_counter_7
    8 -> R.drawable.ic_counter_8
    9 -> R.drawable.ic_counter_9
    else -> null
}

/** Localized pass count, e.g. "2×". */
@Composable
fun cleaningIterationsTitle(count: Int): String = stringResource(R.string.cleaning_iterations_count, count)

/**
 * Map with a panel. Portrait: optional header at the top, panel at the bottom above the map. Landscape:
 * header and panel in the right half. The map is fitted into the free area; the panel height only grows so
 * the map does not jump when the selection kind changes.
 */
@Composable
fun MapWithPanel(
    map: @Composable (MapInsets) -> Unit,
    panel: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        val isLandscape = maxWidth > maxHeight
        val maxPanelHeight = maxHeight * MAP_PANEL_MAX_HEIGHT_FRACTION
        var panelHeight by remember(isLandscape, maxWidth) { mutableFloatStateOf(0f) }
        // The map draws beyond its bounds while zooming; clipToBounds keeps it within its area so it does not
        // extend over the selection bar or the top bar.
        if (isLandscape) {
            val half = maxWidth / 2
            Box(Modifier.fillMaxSize().clipToBounds()) {
                map(MapInsets(right = with(density) { half.toPx() }))
                Column(Modifier.align(Alignment.TopEnd).width(half)) {
                    // Own background (like the area behind the map) so the map disappears below the bar.
                    header?.let { Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) { it() } }
                    panel()
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                header?.invoke()
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                    map(MapInsets(bottom = panelHeight))
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .heightIn(max = maxPanelHeight)
                            .onSizeChanged { panelHeight = maxOf(panelHeight, it.height.toFloat()) },
                    ) { panel() }
                }
            }
        }
    }
}

/** Floating panel above the map (iOS: glass effect). Only scrolls when space runs out. */
@Composable
fun MapPanel(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp),
    ) {
        Box(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { content() }
    }
}

/** Preset picker (mode, fan speed, water) as a row with a dropdown menu. */
@Composable
fun PresetPicker(
    title: String,
    @DrawableRes icon: Int,
    options: List<String>,
    selection: String?,
    select: suspend (String) -> Unit,
) {
    if (options.isEmpty()) return
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    MenuOptionRow(
        title = title,
        icon = icon,
        valueText = selection?.let { presetDisplayText(resources, it, icon) } ?: stringResource(R.string.common_select),
        options = options.map { presetDisplayText(resources, it, icon) to it },
        selection = selection,
        onSelect = { option -> if (option != null && option != selection) scope.launch { select(option) } },
    )
}
