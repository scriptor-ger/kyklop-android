// Editing a routine, including its room, weekday and preset selection. On Android, weekdays appear as chips
// directly in the form (iOS: separate selection list), the start time uses the Material time picker, and the
// passes use minus/plus buttons (iOS: stepper).
// iOS counterpart: Routinen/TimerDetailView.swift.

package de.moritzclauss.kyklop.routinen

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.DestructiveConfirmation
import de.moritzclauss.kyklop.main.KyklopScreen
import de.moritzclauss.kyklop.main.MenuOptionRow
import de.moritzclauss.kyklop.main.TimeSelectionDialog
import de.moritzclauss.kyklop.main.OptionRow
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.RobotTimer
import de.moritzclauss.kyklop.main.RobotControls
import de.moritzclauss.kyklop.main.RobotTimerActionParameters
import de.moritzclauss.kyklop.main.RobotTimerProperties
import de.moritzclauss.kyklop.main.RobotTimerPreAction
import de.moritzclauss.kyklop.main.RobotTimerPreActionParameters
import de.moritzclauss.kyklop.main.SectionFooter
import de.moritzclauss.kyklop.main.SectionHeader
import de.moritzclauss.kyklop.main.convertedFromLocalToUTC
import de.moritzclauss.kyklop.main.convertedFromUTCToLocal
import de.moritzclauss.kyklop.main.orderedWeekdays
import de.moritzclauss.kyklop.main.presetDisplayText
import de.moritzclauss.kyklop.main.readableWidth
import de.moritzclauss.kyklop.main.weekdayName
import de.moritzclauss.kyklop.main.weekdaySummary
import java.text.Collator
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

/** Room of a routine with a readable name. */
data class TimerSegment(val id: String, val name: String)

/**
 * Editing state of a routine: in local time, with the presets from the pre-actions moved into the parameters
 * so the form can show them directly.
 */
internal fun initialDraft(timer: RobotTimer, isNew: Boolean): RobotTimer {
    val local = if (isNew) timer else timer.convertedFromUTCToLocal()
    var params = local.action.params
    for (preAction in local.preActions) {
        params = when (preAction.type) {
            "operation_mode_control" -> params.copy(operationMode = preAction.params.value)
            "fan_speed_control" -> params.copy(fanSpeed = preAction.params.value)
            "water_usage_control" -> params.copy(waterGrade = preAction.params.value)
            else -> params
        }
    }
    return local.copy(action = local.action.copy(params = params))
}

/**
 * Converts the editing state into the format Valetudo expects (UTC, presets as pre-actions). [maxIterations]
 * clamps passes that are too high, but only if the maximum is known (2 or more).
 */
internal fun timerForAPI(draft: RobotTimer, offsetMinutes: Int? = null, maxIterations: Int = 1): RobotTimer {
    val timer = if (offsetMinutes == null) draft.convertedFromLocalToUTC() else draft.convertedFromLocalToUTC(offsetMinutes)
    var action = timer.action
    action = if (action.params.segmentIds.isNullOrEmpty()) {
        action.copy(type = "full_cleanup", params = action.params.copy(segmentIds = null, iterations = null, customOrder = null))
    } else {
        val iterations = action.params.iterations
        // Only clamp if the maximum is known; otherwise the stored value stays unchanged.
        val clamped = if (maxIterations >= 2 && iterations != null) minOf(iterations, maxIterations) else iterations
        action.copy(type = "segment_cleanup", params = action.params.copy(iterations = clamped))
    }
    val preActions = listOfNotNull(
        action.params.operationMode?.let { RobotTimerPreAction("operation_mode_control", RobotTimerPreActionParameters(it)) },
        action.params.fanSpeed?.let { RobotTimerPreAction("fan_speed_control", RobotTimerPreActionParameters(it)) },
        action.params.waterGrade?.let { RobotTimerPreAction("water_usage_control", RobotTimerPreActionParameters(it)) },
    )
    return timer.copy(
        action = action.copy(params = action.params.copy(operationMode = null, fanSpeed = null, waterGrade = null)),
        preActions = preActions,
    )
}

/**
 * Which settings a routine offers. As long as the timer properties are not loaded, only the robot's
 * capabilities and preset lists decide.
 */
internal class RoutineSupport(controls: RobotControls, private val properties: RobotTimerProperties?) {
    /** Room selection only if the robot knows rooms and offers routines for individual rooms. */
    val roomSelection = "MapSegmentationCapability" in controls.capabilities &&
        properties?.supportedActions?.contains("segment_cleanup") != false

    /**
     * A preset appears only if the robot provides values for it and Valetudo allows it as a pre-action of a
     * routine.
     */
    private fun preAction(type: String, options: List<String>) =
        options.isNotEmpty() && properties?.supportedPreActions?.contains(type) != false

    val operationMode = preAction("operation_mode_control", controls.operationModes)
    val fanSpeed = preAction("fan_speed_control", controls.fanSpeeds)
    val waterGrade = preAction("water_usage_control", controls.waterGrades)
    val hasPresetOptions = operationMode || fanSpeed || waterGrade

    val maxIterations = controls.maxSegmentIterations

    /**
     * Passes only apply to routines with selected rooms; with "All Rooms", Valetudo discards the value.
     * Without at least two allowed passes, the selection is omitted.
     */
    fun showsIterations(params: RobotTimerActionParameters) =
        roomSelection && !params.segmentIds.isNullOrEmpty() && maxIterations >= 2

    /** A stored value above the robot's maximum is shown as the maximum. */
    fun displayedIterations(params: RobotTimerActionParameters) = minOf(params.iterations ?: 1, maxOf(maxIterations, 1))
}

/** Rooms available for routines, sorted by name. */
@Composable
internal fun timerRooms(connection: RobotConnection): List<TimerSegment> {
    val resources = LocalResources.current
    return connection.visibleSegments.map { TimerSegment(it.id, it.name ?: resources.getString(R.string.rooms_unnamed, it.id)) }
}

/**
 * Creates or edits a Valetudo timer. The draft is edited in local time and converted back to UTC when saving;
 * presets are edited as action parameters and stored as pre-actions.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimerDetailView(
    connection: RobotConnection,
    draft: RobotTimer,
    onDraftChange: (RobotTimer) -> Unit,
    isNew: Boolean,
    onClose: () -> Unit,
    onOpenRooms: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var isSaving by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    var showsDeleteConfirmation by remember { mutableStateOf(false) }
    var showsTimePicker by remember { mutableStateOf(false) }
    val params = draft.action.params
    val support = RoutineSupport(connection.controls, connection.timerProperties)
    fun updateParams(change: (RobotTimerActionParameters) -> RobotTimerActionParameters) =
        onDraftChange(draft.copy(action = draft.action.copy(params = change(params))))

    BackHandler(enabled = !isSaving, onBack = onClose)

    KyklopScreen(
        title = stringResource(if (isNew) R.string.routines_add else R.string.routines_edit),
        navigationIcon = {
            IconButton(onClick = onClose, enabled = !isSaving) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.common_cancel))
            }
        },
        actions = {
            IconButton(
                onClick = {
                    scope.launch {
                        isSaving = true
                        connection.saveTimer(timerForAPI(draft, maxIterations = support.maxIterations), isNew)
                        isSaving = false
                        if (connection.commandErrorMessage == null) onClose()
                    }
                },
                enabled = !isSaving,
            ) {
                Icon(painterResource(R.drawable.ic_check), contentDescription = stringResource(R.string.common_done))
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.readableWidth()) {
                item { SectionHeader(stringResource(R.string.routines_detail_section)) }
                item {
                    OutlinedTextField(
                        value = draft.label ?: "",
                        onValueChange = { onDraftChange(draft.copy(label = it.ifEmpty { null })) },
                        label = { Text(stringResource(R.string.common_name)) },
                        placeholder = { Text(stringResource(R.string.routines_defaultName)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    )
                }

                item { SectionHeader(stringResource(R.string.routines_timer_section)) }
                item {
                    ListItem(
                        trailingContent = { Switch(checked = draft.enabled, onCheckedChange = null) },
                        modifier = Modifier.clickable(role = Role.Switch) { onDraftChange(draft.copy(enabled = !draft.enabled)) },
                    ) { Text(stringResource(R.string.routines_timer_active)) }
                }
                if (draft.enabled) {
                    item {
                        ListItem(
                            trailingContent = {
                                Text(
                                    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(LocalTime.of(draft.hour, draft.minute)),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            },
                            modifier = Modifier.clickable { showsTimePicker = true },
                        ) { Text(stringResource(R.string.routines_startTime)) }
                    }
                    item {
                        ListItem(
                            supportingContent = {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(top = 8.dp),
                                ) {
                                    orderedWeekdays().forEach { day ->
                                        val isSelected = day in draft.dow
                                        FilterChip(
                                            selected = isSelected,
                                            onClick = {
                                                onDraftChange(draft.copy(dow = if (isSelected) draft.dow - day else draft.dow + day))
                                            },
                                            label = { Text(weekdayName(day)) },
                                            modifier = Modifier.semantics { contentDescription = weekdayName(day, full = true) },
                                        )
                                    }
                                }
                            },
                            trailingContent = {
                                Text(
                                    if (draft.dow.isEmpty()) stringResource(R.string.routines_never) else weekdaySummary(draft.dow),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        ) { Text(stringResource(R.string.routines_repeat)) }
                    }
                    // Valetudo stores UTC; after a daylight saving time change, the start time shifts.
                    item { SectionFooter(stringResource(R.string.common_utcHint)) }
                }

                if (support.roomSelection) {
                    item {
                        val count = params.segmentIds?.size ?: 0
                        ListItem(
                            trailingContent = {
                                Text(
                                    if (count == 0) stringResource(R.string.rooms_all) else stringResource(R.string.selection_selectedCount, count),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            modifier = Modifier.clickable(onClick = onOpenRooms),
                        ) { Text(stringResource(R.string.routines_rooms_label)) }
                    }
                }

                if (support.hasPresetOptions || support.showsIterations(params)) {
                    item { SectionHeader(stringResource(R.string.cleaning_options_title)) }
                }
                if (support.operationMode) {
                    item {
                        TimerPresetPicker(stringResource(R.string.cleaning_operationMode), R.drawable.ic_tune, connection.controls.operationModes, params.operationMode) {
                            updateParams { p -> p.copy(operationMode = it) }
                        }
                    }
                }
                if (support.fanSpeed) {
                    item {
                        TimerPresetPicker(stringResource(R.string.cleaning_fanSpeed), R.drawable.ic_mode_fan_fill1, connection.controls.fanSpeeds, params.fanSpeed) {
                            updateParams { p -> p.copy(fanSpeed = it) }
                        }
                    }
                }
                if (support.waterGrade) {
                    item {
                        TimerPresetPicker(stringResource(R.string.cleaning_waterLevel), R.drawable.ic_water_drop_fill1, connection.controls.waterGrades, params.waterGrade) {
                            updateParams { p -> p.copy(waterGrade = it) }
                        }
                    }
                }
                if (support.showsIterations(params)) {
                    item {
                        val iterations = support.displayedIterations(params)
                        OptionRow(
                            title = pluralStringResource(R.plurals.routines_iterations, iterations, iterations),
                            icon = R.drawable.ic_event_repeat,
                            trailing = {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalIconButton(onClick = { updateParams { it.copy(iterations = iterations - 1) } }, enabled = iterations > 1) {
                                        Icon(painterResource(R.drawable.ic_remove), contentDescription = stringResource(R.string.common_remove))
                                    }
                                    FilledTonalIconButton(onClick = { updateParams { it.copy(iterations = iterations + 1) } }, enabled = iterations < support.maxIterations) {
                                        Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.common_add))
                                    }
                                }
                            },
                        )
                    }
                }
                if (support.hasPresetOptions) {
                    item { SectionFooter(stringResource(R.string.routines_defaults_description)) }
                }

                if (!isNew) {
                    item {
                        OutlinedButton(
                            onClick = { showsDeleteConfirmation = true },
                            enabled = !isDeleting,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                        ) { Text(stringResource(R.string.routines_delete)) }
                    }
                }
            }
        }
    }

    if (showsTimePicker) {
        TimeSelectionDialog(
            title = stringResource(R.string.routines_startTime),
            hour = draft.hour,
            minute = draft.minute,
            onConfirm = { hour, minute ->
                showsTimePicker = false
                onDraftChange(draft.copy(hour = hour, minute = minute))
            },
            onDismiss = { showsTimePicker = false },
        )
    }

    if (showsDeleteConfirmation) {
        DestructiveConfirmation(
            title = stringResource(R.string.routines_delete_confirmation_title),
            confirmTitle = stringResource(R.string.common_delete),
            onConfirm = {
                scope.launch {
                    isDeleting = true
                    connection.deleteTimer(draft.id)
                    isDeleting = false
                    if (connection.commandErrorMessage == null) onClose()
                }
            },
            onDismiss = { showsDeleteConfirmation = false },
        )
    }
}

/** Preset picker; "Default" uses the current settings from Cleaning. */
@Composable
private fun TimerPresetPicker(
    title: String,
    @DrawableRes icon: Int,
    options: List<String>,
    selection: String?,
    onSelect: (String?) -> Unit,
) {
    val resources = LocalResources.current
    val defaultTitle = stringResource(R.string.common_default)
    MenuOptionRow(
        title = title,
        icon = icon,
        valueText = selection?.let { presetDisplayText(resources, it, icon) } ?: defaultTitle,
        options = listOf(defaultTitle to null) + options.map { presetDisplayText(resources, it, icon) to it },
        selection = selection,
        onSelect = onSelect,
    )
}

/** Room selection of a routine; no selection means all rooms. */
@Composable
fun TimerRoomSelectionView(rooms: List<TimerSegment>, selectedIDs: List<String>, onChange: (List<String>) -> Unit, onBack: () -> Unit) {
    val collator = remember { Collator.getInstance() }
    KyklopScreen(title = stringResource(R.string.rooms_title), onBack = onBack) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.readableWidth()) {
                item { SelectionRow(stringResource(R.string.rooms_all), selectedIDs.isEmpty()) { onChange(emptyList()) } }
                items(rooms.sortedWith { first, second -> collator.compare(first.name, second.name) }, key = { it.id }) { room ->
                    SelectionRow(room.name, room.id in selectedIDs) {
                        onChange(if (room.id in selectedIDs) selectedIDs - room.id else selectedIDs + room.id)
                    }
                }
            }
        }
    }
}

/** Row with a check mark for selection lists. */
@Composable
fun SelectionRow(title: String, isSelected: Boolean, onClick: () -> Unit) {
    val stateText = stringResource(if (isSelected) R.string.selection_selected else R.string.selection_notSelected)
    ListItem(
        trailingContent = if (isSelected) ({ Icon(painterResource(R.drawable.ic_check), contentDescription = null) }) else null,
        modifier = Modifier
            .clickable(role = Role.Checkbox, onClick = onClick)
            .semantics { stateDescription = stateText },
    ) { Text(title) }
}
