// Editing mode of the area map, organized in layers. Under Rooms, tapping a room opens its actions (rename,
// symbol, material, split, hide); two rooms can be joined. Under Restrictions and Annotations, objects are
// created, moved and resized directly on the map and then saved together. The layer is chosen from the title
// menu so it is clearly distinct from the cleaning selection (rooms, zones, target).
// iOS counterpart: Karte/MapEditorView.swift.

package de.moritzclauss.kyklop.karte

import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.DeleteIconButton
import de.moritzclauss.kyklop.main.EmptyState
import de.moritzclauss.kyklop.main.MapCoordinate
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.SegmentSymbol
import de.moritzclauss.kyklop.main.ValetudoClient
import de.moritzclauss.kyklop.main.orList
import de.moritzclauss.kyklop.main.runCatchingNonCancellation
import de.moritzclauss.kyklop.reinigung.MapPanel
import de.moritzclauss.kyklop.reinigung.MapWithPanel
import java.util.UUID
import kotlin.math.roundToLong
import kotlinx.coroutines.launch

/** Map editor for rooms, restrictions and annotations. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapEditorView(
    connection: RobotConnection,
    /** Shared with the area view so the map does not need to be reloaded. */
    store: ValetudoMapStore,
    /** Ends editing mode. */
    onFinish: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val resources = LocalResources.current
    /** Rooms selected for editing in tap order, at most two. */
    var selection by remember { mutableStateOf<List<String>>(emptyList()) }
    // Split line placed while splitting a room; `null` outside of splitting.
    var splitLine by remember { mutableStateOf<MapLine?>(null) }
    var supportedMaterials by remember { mutableStateOf<List<String>>(emptyList()) }
    var supportedZoneTypes by remember { mutableStateOf<List<String>>(emptyList()) }
    var supportedAnnotationTypes by remember { mutableStateOf<List<String>>(emptyList()) }
    var renameText by remember { mutableStateOf<String?>(null) }
    var showsSymbolPicker by remember { mutableStateOf(false) }
    var showsJoinConfirmation by remember { mutableStateOf(false) }
    // Layer chosen in the title menu.
    var layer by remember { mutableStateOf(MapEditingLayer.Rooms) }
    /** Unsaved state of the restrictions or annotations; `null` under Rooms. */
    var draft by remember { mutableStateOf<MapObjectDraft?>(null) }
    var selectedObjectID by remember { mutableStateOf<UUID?>(null) }
    var insertionRequest by remember { mutableStateOf<MapObjectKind?>(null) }
    var showsLayerMenu by remember { mutableStateOf(false) }

    val map = store.map
    val capabilities = store.capabilities
    val isDocked = connection.isDocked
    val canRename = "MapSegmentRenameCapability" in capabilities
    val canEditStructure = "MapSegmentEditCapability" in capabilities
    val canSetMaterial = "MapSegmentMaterialControlCapability" in capabilities && supportedMaterials.isNotEmpty()
    val isBusy = connection.isSendingCommand
    val hasUnsavedChanges = draft?.hasChanges == true

    val availableLayers = MapEditingLayer.entries.filter {
        when (it) {
            MapEditingLayer.Rooms -> true
            MapEditingLayer.Restrictions -> "CombinedVirtualRestrictionsCapability" in capabilities
            MapEditingLayer.Annotations -> "MapAnnotationsCapability" in capabilities
        }
    }
    /** Object kinds the robot supports in the current layer. */
    val addableKinds = layer.objectKinds.filter { kind ->
        when {
            kind == MapObjectKind.VirtualWall -> true
            kind.restrictedZoneType != null -> kind.restrictedZoneType in supportedZoneTypes
            else -> kind.rawValue in supportedAnnotationTypes
        }
    }

    /**
     * Rebuilds the draft from the current map as long as it has no unsaved changes, so the view picks up
     * changes made elsewhere.
     */
    fun syncDraft() {
        val currentMap = store.map
        if (layer == MapEditingLayer.Rooms || currentMap == null) {
            draft = null
            return
        }
        val fresh = MapObjectDraft.from(layer, currentMap, supportedAnnotationTypes)
        val existing = draft
        if (existing != null && existing.layer == layer && (existing.hasChanges || existing.matchesContent(fresh))) return
        draft = fresh
        if (fresh.objects.none { it.id == selectedObjectID }) selectedObjectID = null
    }

    // Drops unsaved changes and reloads the draft from the map.
    fun discardDraft() {
        selectedObjectID = null
        draft = null
        syncDraft()
    }

    // Saves pending changes and leaves editing mode; stays if saving fails.
    suspend fun finish() {
        val currentDraft = draft
        val currentMap = store.map
        if (hasUnsavedChanges && currentDraft != null && currentMap != null) {
            val pixelSize = if (currentMap.pixelSize > 0) currentMap.pixelSize else 5.0
            when (currentDraft.layer) {
                MapEditingLayer.Restrictions -> connection.setVirtualRestrictions(currentDraft.virtualRestrictions(pixelSize))
                MapEditingLayer.Annotations -> connection.setMapAnnotations(currentDraft.annotations(pixelSize))
                MapEditingLayer.Rooms -> Unit
            }
            if (connection.commandErrorMessage != null) return
            // The saved state becomes the new baseline until the map confirms it.
            draft = currentDraft.committed(pixelSize)
            selectedObjectID = null
        }
        onFinish()
    }

    LaunchedEffect(capabilities) {
        val api = ValetudoClient()
        val configuration = connection.configuration
        if ("MapSegmentMaterialControlCapability" in capabilities) {
            supportedMaterials = runCatchingNonCancellation { api.segmentMaterialProperties(configuration).supportedMaterials }.orEmpty()
        }
        if ("CombinedVirtualRestrictionsCapability" in capabilities) {
            supportedZoneTypes = runCatchingNonCancellation { api.virtualRestrictionProperties(configuration).supportedRestrictedZoneTypes }.orEmpty()
        }
        if ("MapAnnotationsCapability" in capabilities) {
            supportedAnnotationTypes = runCatchingNonCancellation { api.mapAnnotationProperties(configuration).supportedAnnotationTypes }.orEmpty()
        }
    }
    LaunchedEffect(layer, supportedAnnotationTypes, map?.let(MapScene::renderKey)) { syncDraft() }
    LaunchedEffect(availableLayers) { if (layer !in availableLayers) layer = MapEditingLayer.Rooms }
    // After splitting or joining, old segment IDs no longer exist.
    val segmentIDs = map?.let(::segmentIDs).orEmpty()
    LaunchedEffect(segmentIDs) { selection = selection.filter { it in segmentIDs } }

    // Leaving is only possible via Cancel or Done; the back gesture cancels.
    BackHandler(enabled = !isBusy) {
        discardDraft()
        onFinish()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Box {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = if (availableLayers.size > 1 && !hasUnsavedChanges) {
                                Modifier.clickable(role = Role.DropdownList) { showsLayerMenu = true }
                            } else {
                                Modifier
                            },
                        ) {
                            Text(stringResource(layer.title))
                            if (availableLayers.size > 1) {
                                Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = stringResource(R.string.map_layer))
                            }
                        }
                        // Unsaved changes must be saved or discarded first.
                        DropdownMenu(expanded = showsLayerMenu, onDismissRequest = { showsLayerMenu = false }) {
                            availableLayers.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(option.title)) },
                                    trailingIcon = if (option == layer) ({ Icon(painterResource(R.drawable.ic_check), null) }) else null,
                                    onClick = {
                                        showsLayerMenu = false
                                        if (option != layer) {
                                            layer = option
                                            selection = emptyList()
                                            splitLine = null
                                            draft = null
                                        }
                                    },
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { discardDraft(); onFinish() }, enabled = !isBusy) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.common_cancel))
                    }
                },
                actions = {
                    IconButton(onClick = { scope.launch { finish() } }, enabled = !isBusy) {
                        Icon(painterResource(R.drawable.ic_check), contentDescription = stringResource(R.string.common_done))
                    }
                },
            )
        },
    ) { padding ->
        if (map == null) {
            EmptyState(stringResource(R.string.map_unavailable_title), R.drawable.ic_map, Modifier.padding(padding))
            return@Scaffold
        }
        MapWithPanel(
            modifier = Modifier.padding(padding),
            map = { insets ->
                MapSceneView(
                    map = map,
                    selectedSegmentIDs = selection.toSet(),
                    hiddenSegmentIDs = connection.hiddenSegmentIDs,
                    segmentSymbols = connection.segmentSymbols,
                    splitLine = splitLine,
                    onSplitLineChange = { splitLine = it },
                    objectEditing = if (layer == MapEditingLayer.Rooms) {
                        null
                    } else {
                        MapObjectEditing(
                            objects = draft?.objects.orEmpty(),
                            onObjectsChange = { objects -> draft = draft?.copy(objects = objects) },
                            editedObjectTypes = layer.objectKinds.map { it.rawValue }.toSet(),
                            selectedObjectID = selectedObjectID,
                            onSelectObject = { selectedObjectID = it },
                            insertionRequest = insertionRequest,
                            onInsertionHandled = { insertionRequest = null },
                        )
                    },
                    onSegmentTapped = { id ->
                        // While a split line is being placed, the selection stays fixed.
                        if (splitLine == null) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            selection = when {
                                id in selection -> selection - id
                                // Without joining there is no double selection; the new room replaces the old
                                // one.
                                !canEditStructure -> listOf(id)
                                selection.size < 2 -> selection + id
                                else -> listOf(id)
                            }
                        }
                    },
                    showsActivity = false,
                    fitInsets = insets,
                )
            },
            panel = {
                if (layer == MapEditingLayer.Rooms) {
                    MapPanel {
                        RoomManagementContent(
                            connection = connection,
                            map = map,
                            selection = selection,
                            splitLine = splitLine,
                            isDocked = isDocked,
                            isBusy = isBusy,
                            canRename = canRename,
                            canEditStructure = canEditStructure,
                            canSetMaterial = canSetMaterial,
                            supportedMaterials = supportedMaterials,
                            onClear = {
                                selection = emptyList()
                                splitLine = null
                            },
                            onRename = { renameText = roomName(it, map, resources) },
                            onChangeSymbol = { showsSymbolPicker = true },
                            onSetMaterial = { id, material ->
                                scope.launch {
                                    connection.setSegmentMaterial(id, material)
                                    store.refresh()
                                }
                            },
                            onBeginSplit = { id -> splitLine = initialSplitLine(id, map) },
                            onCancelSplit = { splitLine = null },
                            onSplit = {
                                scope.launch {
                                    val id = selection.firstOrNull() ?: return@launch
                                    val line = splitLine ?: return@launch
                                    val scale = if (map.pixelSize > 0) map.pixelSize else 5.0
                                    fun coordinate(x: Float, y: Float) =
                                        MapCoordinate((x * scale).roundToLong().toDouble(), (y * scale).roundToLong().toDouble())
                                    connection.splitSegment(id, coordinate(line.start.x, line.start.y), coordinate(line.end.x, line.end.y))
                                    splitLine = null
                                    selection = emptyList()
                                    store.refresh()
                                }
                            },
                            onJoin = { showsJoinConfirmation = true },
                        )
                    }
                } else {
                    MapPanel {
                        ObjectPanelContent(
                            layer = layer,
                            selected = draft?.objects?.firstOrNull { it.id == selectedObjectID },
                            addableKinds = addableKinds,
                            isBusy = isBusy,
                            onAdd = { insertionRequest = it },
                            onDelete = { id ->
                                draft = draft?.let { current -> current.copy(objects = current.objects.filterNot { it.id == id }) }
                                selectedObjectID = null
                            },
                            onDeselect = { selectedObjectID = null },
                        )
                    }
                }
            },
        )
    }

    renameText?.let { text ->
        AlertDialog(
            onDismissRequest = { renameText = null },
            title = { Text(stringResource(R.string.map_editor_rename_title)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { renameText = it },
                    label = { Text(stringResource(R.string.common_name)) },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = text.trim()
                        val id = selection.firstOrNull()
                        renameText = null
                        if (name.isNotEmpty() && id != null) {
                            scope.launch {
                                connection.renameSegment(id, name)
                                store.refresh()
                            }
                        }
                    },
                ) { Text(stringResource(R.string.common_rename)) }
            },
            dismissButton = { TextButton(onClick = { renameText = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    if (showsJoinConfirmation) {
        AlertDialog(
            onDismissRequest = { showsJoinConfirmation = false },
            title = { Text(stringResource(R.string.map_join_title)) },
            text = { Text(stringResource(R.string.map_join_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showsJoinConfirmation = false
                        if (selection.size == 2) {
                            scope.launch {
                                connection.joinSegments(selection[0], selection[1])
                                selection = emptyList()
                                store.refresh()
                            }
                        }
                    },
                ) { Text(stringResource(R.string.common_join)) }
            },
            dismissButton = { TextButton(onClick = { showsJoinConfirmation = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    val symbolRoom = selection.firstOrNull()
    if (showsSymbolPicker && symbolRoom != null && map != null) {
        SymbolPicker(
            custom = connection.segmentSymbols[symbolRoom],
            current = SegmentSymbol.systemName(roomName(symbolRoom, map, resources), connection.segmentSymbols[symbolRoom]),
            onSelect = { symbol ->
                connection.setSegmentSymbol(symbolRoom, symbol)
                showsSymbolPicker = false
            },
            onDismiss = { showsSymbolPicker = false },
        )
    }
}

/** Panel for the selected rooms: rename, symbol, material, hide, split and join. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomManagementContent(
    connection: RobotConnection,
    map: ValetudoMap,
    selection: List<String>,
    splitLine: MapLine?,
    isDocked: Boolean,
    isBusy: Boolean,
    canRename: Boolean,
    canEditStructure: Boolean,
    canSetMaterial: Boolean,
    supportedMaterials: List<String>,
    onClear: () -> Unit,
    onRename: (String) -> Unit,
    onChangeSymbol: () -> Unit,
    onSetMaterial: (String, String) -> Unit,
    onBeginSplit: (String) -> Unit,
    onCancelSplit: () -> Unit,
    onSplit: () -> Unit,
    onJoin: () -> Unit,
) {
    val resources = LocalResources.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val first = selection.firstOrNull()
        when {
            splitLine != null && first != null -> {
                Text(stringResource(R.string.map_split_hint, roomName(first, map, resources)), style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = onCancelSplit) { Text(stringResource(R.string.common_cancel)) }
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = onSplit, enabled = isDocked && !isBusy) {
                        ButtonIcon(R.drawable.ic_vertical_split)
                        Text(stringResource(R.string.common_split))
                    }
                }
            }
            selection.size == 2 -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        selection.joinToString(" & ") { roomName(it, map, resources) },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        modifier = Modifier.weight(1f),
                    )
                    DoneButton(onClear)
                }
                OutlinedButton(onClick = onJoin, enabled = isDocked && !isBusy) {
                    ButtonIcon(R.drawable.ic_join)
                    Text(stringResource(R.string.common_join))
                }
            }
            first != null -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        painterResource(SegmentSymbol.drawable(SegmentSymbol.systemName(roomName(first, map, resources), connection.segmentSymbols[first]))),
                        contentDescription = null,
                    )
                    Text(roomName(first, map, resources), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    DoneButton(onClear)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (canRename) {
                        PanelButton(R.drawable.ic_edit, stringResource(R.string.common_rename), isDocked && !isBusy) { onRename(first) }
                    }
                    // The symbol is only stored in the app and therefore does not require the robot to be
                    // docked.
                    PanelButton(R.drawable.ic_category, stringResource(R.string.map_segment_symbol), true, onChangeSymbol)
                    if (canSetMaterial) {
                        MaterialMenu(
                            current = segmentMaterial(first, map),
                            materials = supportedMaterials,
                            enabled = isDocked && !isBusy,
                        ) { onSetMaterial(first, it) }
                    }
                    if (canEditStructure) {
                        PanelButton(R.drawable.ic_vertical_split, stringResource(R.string.common_split), isDocked && !isBusy) { onBeginSplit(first) }
                    }
                    val isHidden = first in connection.hiddenSegmentIDs
                    val visibleCount = (segmentIDs(map) - connection.hiddenSegmentIDs).size
                    PanelButton(
                        if (isHidden) R.drawable.ic_visibility else R.drawable.ic_visibility_off,
                        stringResource(if (isHidden) R.string.map_segment_show else R.string.map_segment_hide),
                        isHidden || visibleCount > 1,
                    ) {
                        if (isHidden) {
                            connection.setSegmentHidden(first, false)
                        } else if (visibleCount > 1) {
                            connection.setSegmentHidden(first, true)
                        }
                    }
                }
            }
            else -> Text(
                managementHint(resources, canRename, canSetMaterial, canEditStructure),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (selection.isNotEmpty() && !isDocked) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_warning), contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    stringResource(R.string.map_editor_docked),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Panel for the restrictions or annotations layer: adds objects and deletes the selected one. */
@Composable
private fun ObjectPanelContent(
    layer: MapEditingLayer,
    selected: MapEditableObject?,
    addableKinds: List<MapObjectKind>,
    isBusy: Boolean,
    onAdd: (MapObjectKind) -> Unit,
    onDelete: (UUID) -> Unit,
    onDeselect: () -> Unit,
) {
    var showsAddMenu by remember { mutableStateOf(false) }
    if (selected != null) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(painterResource(selected.kind.icon), contentDescription = null)
                Text(stringResource(selected.kind.title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                DeleteIconButton(onClick = { onDelete(selected.id) })
                DoneButton(onDeselect)
            }
            Text(
                stringResource(R.string.map_object_edit_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(if (layer == MapEditingLayer.Restrictions) R.string.map_editor_restrictions_help else R.string.map_editor_annotations_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Box {
            Button(onClick = { showsAddMenu = true }, enabled = addableKinds.isNotEmpty() && !isBusy) {
                ButtonIcon(R.drawable.ic_add)
                Text(stringResource(R.string.common_add))
            }
            DropdownMenu(expanded = showsAddMenu, onDismissRequest = { showsAddMenu = false }) {
                addableKinds.forEach { kind ->
                    DropdownMenuItem(
                        text = { Text(stringResource(kind.title)) },
                        leadingIcon = { Icon(painterResource(kind.icon), contentDescription = null) },
                        onClick = {
                            showsAddMenu = false
                            onAdd(kind)
                        },
                    )
                }
            }
        }
    }
}

/** Menu for a room's floor material, limited to the materials the robot supports. */
@Composable
private fun MaterialMenu(current: String?, materials: List<String>, enabled: Boolean, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        PanelButton(R.drawable.ic_layers, stringResource(R.string.map_segment_material), enabled) { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            materials.forEach { material ->
                DropdownMenuItem(
                    text = { Text(materialLabel(material)) },
                    trailingIcon = if (material == current) ({ Icon(painterResource(R.drawable.ic_check), null) }) else null,
                    onClick = {
                        expanded = false
                        onSelect(material)
                    },
                )
            }
        }
    }
}

/** Symbol picker for a room. "Automatic" returns to the name-based rules. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SymbolPicker(custom: String?, current: String, onSelect: (String?) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.map_segment_symbol), style = MaterialTheme.typography.titleLarge)
            OutlinedButton(
                onClick = { onSelect(null) },
                modifier = Modifier.semantics { selected = custom == null },
            ) {
                ButtonIcon(if (custom == null) R.drawable.ic_check else R.drawable.ic_auto_fix_high)
                Text(stringResource(R.string.map_segment_symbol_automatic))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SegmentSymbol.choices.forEach { symbol ->
                    val isSelected = symbol == current
                    Surface(
                        onClick = { onSelect(symbol) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(52.dp).semantics { selected = isSelected },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(painterResource(SegmentSymbol.drawable(symbol)), contentDescription = null)
                        }
                    }
                }
            }
        }
    }
}

/** Outlined panel button with a leading icon. */
@Composable
private fun PanelButton(@DrawableRes icon: Int, title: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
        ButtonIcon(icon)
        Text(title)
    }
}

/** Icon with the standard size and spacing for buttons. */
@Composable
private fun ButtonIcon(@DrawableRes icon: Int) {
    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
}

/**
 * Closes the editing panel of an object or room. Shown as text instead of a symbol so there is no second
 * check mark next to the save check mark in the bar, while the function stays clear. Like in iOS, this is the
 * prominent button; join and split are only outlined.
 */
@Composable
private fun DoneButton(onClick: () -> Unit) {
    Button(onClick = onClick) { Text(stringResource(R.string.common_done)) }
}

/** IDs of all rooms in the map. */
private fun segmentIDs(map: ValetudoMap): Set<String> =
    map.layers.mapNotNull { if (it.type == "segment") it.metaData.segmentId else null }.toSet()

/** Name of a room, or a numbered fallback for unnamed rooms. */
private fun roomName(id: String, map: ValetudoMap, resources: Resources): String =
    map.layers.firstOrNull { it.type == "segment" && it.metaData.segmentId == id }?.metaData?.name
        ?: resources.getString(R.string.rooms_unnamed, id)

/** Floor material Valetudo reports for a room. */
private fun segmentMaterial(id: String, map: ValetudoMap): String? =
    map.layers.firstOrNull { it.type == "segment" && it.metaData.segmentId == id }?.metaData?.material

/** Split line of 75 cm to each side through the room's centroid. */
private fun initialSplitLine(id: String, map: ValetudoMap): MapLine? {
    val (x, y) = MapScene.segmentCentroid(id, map) ?: return null
    val half = (75 / (if (map.pixelSize > 0) map.pixelSize else 5.0)).toFloat()
    return MapLine(androidx.compose.ui.geometry.Offset(x - half, y), androidx.compose.ui.geometry.Offset(x + half, y))
}

/** Localized name of a floor material; unknown values are shown as reported. */
@Composable
private fun materialLabel(material: String): String = when (material) {
    "generic" -> stringResource(R.string.map_material_generic)
    "tile" -> stringResource(R.string.map_material_tile)
    "wood" -> stringResource(R.string.map_material_wood)
    "wood_horizontal" -> stringResource(R.string.map_material_woodHorizontal)
    "wood_vertical" -> stringResource(R.string.map_material_woodVertical)
    "carpet" -> stringResource(R.string.map_material_carpet)
    "carpet_low" -> stringResource(R.string.map_material_carpetLow)
    "carpet_high" -> stringResource(R.string.map_material_carpetHigh)
    else -> material
}

/** Only names the actions the robot supports; hiding is always possible. */
private fun managementHint(resources: Resources, canRename: Boolean, canSetMaterial: Boolean, canEditStructure: Boolean): String {
    val actions = buildList {
        if (canRename) add(resources.getString(R.string.map_manage_hint_rename))
        if (canSetMaterial) add(resources.getString(R.string.map_manage_hint_material))
        if (canEditStructure) add(resources.getString(R.string.map_manage_hint_split))
        add(resources.getString(R.string.map_manage_hint_hide))
    }
    val hint = resources.getString(R.string.map_manage_hint_actions, orList(resources, actions))
    return if (canEditStructure) hint + " " + resources.getString(R.string.map_manage_hint_join) else hint
}
