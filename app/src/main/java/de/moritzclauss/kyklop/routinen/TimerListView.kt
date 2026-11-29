// List of routines (Valetudo timers) with row display and context menu.
// iOS counterpart: Routinen/TimerListView.swift.

package de.moritzclauss.kyklop.routinen

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.KyklopNavDisplay
import de.moritzclauss.kyklop.main.CompactActionButton
import de.moritzclauss.kyklop.main.ConnectionUnavailableView
import de.moritzclauss.kyklop.main.DestructiveConfirmation
import de.moritzclauss.kyklop.main.EmptyState
import de.moritzclauss.kyklop.main.KyklopScreen
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.RobotSwitcherMenu
import de.moritzclauss.kyklop.main.RobotTimer
import de.moritzclauss.kyklop.main.SectionFooter
import de.moritzclauss.kyklop.main.SwipeToDeleteBox
import de.moritzclauss.kyklop.main.convertedFromUTCToLocal
import de.moritzclauss.kyklop.main.currentUTCOffsetMinutes
import de.moritzclauss.kyklop.main.new
import de.moritzclauss.kyklop.main.weekdaySummary
import de.moritzclauss.kyklop.reinigung.RefreshableList
import de.moritzclauss.kyklop.ui.theme.LocalStatusColors
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** Destinations in the Routines tab. */
@Serializable
sealed interface RoutinesRoute : NavKey {
    @Serializable data object List : RoutinesRoute
    @Serializable data object Detail : RoutinesRoute
    @Serializable data object Rooms : RoutinesRoute
}

/** Routine being edited; kept across the detail and room selection screens. */
private data class TimerDraft(val timer: RobotTimer, val isNew: Boolean)

/** Root page of the Routines tab and its navigation stack. */
@Composable
fun TimerListView(connection: RobotConnection) {
    val backStack = rememberNavBackStack(RoutinesRoute.List)
    var draft by remember { mutableStateOf<TimerDraft?>(null) }
    val back: () -> Unit = { if (backStack.size > 1) backStack.removeLastOrNull() }
    fun openEditor(timer: RobotTimer, isNew: Boolean) {
        draft = TimerDraft(initialDraft(timer, isNew), isNew)
        backStack.add(RoutinesRoute.Detail)
    }

    KyklopNavDisplay(
        backStack = backStack,
        onBack = back,
        entryProvider = entryProvider {
            entry<RoutinesRoute.List> {
                TimerListScreen(
                    connection,
                    onAdd = { openEditor(RobotTimer.new(), isNew = true) },
                    onEdit = { openEditor(it, isNew = false) },
                )
            }
            // A sheet in iOS; a full-screen page with close and save actions on Android.
            entry<RoutinesRoute.Detail> {
                val current = draft
                if (current != null) {
                    TimerDetailView(
                        connection = connection,
                        draft = current.timer,
                        onDraftChange = { draft = current.copy(timer = it) },
                        isNew = current.isNew,
                        onClose = back,
                        onOpenRooms = { backStack.add(RoutinesRoute.Rooms) },
                    )
                }
            }
            entry<RoutinesRoute.Rooms> {
                val current = draft
                if (current != null) {
                    TimerRoomSelectionView(
                        rooms = timerRooms(connection),
                        selectedIDs = current.timer.action.params.segmentIds.orEmpty(),
                        onChange = { ids ->
                            val params = current.timer.action.params.copy(segmentIds = ids)
                            draft = current.copy(timer = current.timer.copy(action = current.timer.action.copy(params = params)))
                        },
                        onBack = back,
                    )
                }
            }
        },
    )
}

/**
 * Lists all timers sorted by their next weekday and time, with actions to run, edit, toggle and delete them.
 */
@Composable
private fun TimerListScreen(connection: RobotConnection, onAdd: () -> Unit, onEdit: (RobotTimer) -> Unit) {
    var timerPendingDeletion by remember { mutableStateOf<RobotTimer?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(connection) { connection.refreshTimers() }

    KyklopScreen(
        title = stringResource(R.string.routines_title),
        actions = { RobotSwitcherMenu(connection) },
        floatingActionButton = {
            if (connection.errorMessage == null) {
                ExtendedFloatingActionButton(
                    onClick = onAdd,
                    icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                    text = { Text(stringResource(R.string.routines_add)) },
                )
            }
        },
    ) { padding ->
        val errorMessage = connection.errorMessage
        when {
            errorMessage != null -> ConnectionUnavailableView(errorMessage, Modifier.padding(padding)) { connection.refresh() }
            connection.isLoadingTimers && connection.timers.isEmpty() ->
                Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            connection.timers.isEmpty() -> EmptyState(
                title = stringResource(R.string.routines_empty_title),
                icon = R.drawable.ic_event_busy,
                message = stringResource(R.string.routines_empty_description),
                modifier = Modifier.padding(padding),
            )
            else -> RefreshableList(
                onRefresh = {
                    connection.refresh()
                    connection.refreshTimers()
                },
                modifier = Modifier.padding(padding),
                contentPadding = PaddingValues(bottom = 88.dp),
            ) {
                items(sortedTimers(connection.timers), key = { it.id }) { timer ->
                    SwipeToDeleteBox(onDelete = { timerPendingDeletion = timer }) {
                        TimerRow(
                            timer = timer,
                            onEdit = { onEdit(timer) },
                            onToggleEnabled = {
                                scope.launch { connection.saveTimer(timer.copy(enabled = !timer.enabled), isNew = false) }
                            },
                            onDelete = { timerPendingDeletion = timer },
                            onRun = {
                                connection.executeTimer(timer.id)
                                connection.commandErrorMessage == null
                            },
                        )
                    }
                }
                item { SectionFooter(stringResource(R.string.routines_hint)) }
            }
        }
    }

    timerPendingDeletion?.let { timer ->
        DestructiveConfirmation(
            title = stringResource(R.string.routines_delete_confirmation_title),
            confirmTitle = stringResource(R.string.common_delete),
            onConfirm = { scope.launch { connection.deleteTimer(timer.id) } },
            onDismiss = { timerPendingDeletion = null },
        )
    }
}

/** Active routines by first weekday (Monday first) and time, routines without a timer at the end. */
internal fun sortedTimers(timers: List<RobotTimer>, offsetMinutes: Int = currentUTCOffsetMinutes()): List<RobotTimer> =
    timers
        .map { it to it.convertedFromUTCToLocal(offsetMinutes) }
        .sortedWith(
            compareBy(
                { (_, local) -> if (local.isScheduled) local.dow.minOf { day -> day.coerceIn(0, 6).let { if (it == 0) 7 else it } } else 8 },
                { (_, local) -> if (local.isScheduled) local.hour else 0 },
                { (_, local) -> if (local.isScheduled) local.minute else 0 },
                { (_, local) -> local.id },
            ),
        )
        .map { it.first }

private val RobotTimer.isScheduled: Boolean get() = enabled && dow.isNotEmpty()

/** A timer row showing name, weekdays and local time. Valetudo stores timers in UTC. */
@Composable
private fun TimerRow(
    timer: RobotTimer,
    onEdit: () -> Unit,
    onToggleEnabled: () -> Unit,
    onDelete: () -> Unit,
    onRun: suspend () -> Boolean,
) {
    val localTimer = timer.convertedFromUTCToLocal()
    val hasActiveTimer = localTimer.enabled && localTimer.dow.isNotEmpty()
    val name = localTimer.label ?: stringResource(R.string.routines_defaultName)
    // Formatted per locale so 12-hour locales are shown correctly.
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(LocalTime.of(localTimer.hour, localTimer.minute))
    val days = weekdaySummary(localTimer.dow)
    val noTimer = stringResource(R.string.routines_manual)
    val colors = LocalStatusColors.current
    var showsMenu by remember { mutableStateOf(false) }

    Box {
        ListItem(
            modifier = Modifier.combinedClickable(onClick = onEdit, onLongClick = { showsMenu = true }),
            leadingContent = {
                Icon(
                    painterResource(if (hasActiveTimer) R.drawable.ic_event_repeat else R.drawable.ic_event_busy),
                    contentDescription = null,
                    tint = if (hasActiveTimer) colors.okay else colors.neutral,
                )
            },
            supportingContent = {
                // TalkBack should not read the separator.
                val text = if (hasActiveTimer) "$days | $time" else noTimer
                val spoken = if (hasActiveTimer) "$days, $time" else noTimer
                Text(text, modifier = Modifier.clearAndSetSemantics { contentDescription = spoken; stateDescription = spoken })
            },
            trailingContent = {
                CompactActionButton(R.drawable.ic_play_arrow_fill1, stringResource(R.string.routines_runNow), action = onRun)
            },
        ) { Text(name, fontWeight = FontWeight.Bold) }
        DropdownMenu(expanded = showsMenu, onDismissRequest = { showsMenu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.common_edit)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_edit), null) },
                onClick = {
                    showsMenu = false
                    onEdit()
                },
            )
            // Without weekdays the routine counts as "No Timer" anyway; activating it would have no effect.
            if (timer.dow.isNotEmpty()) {
                DropdownMenuItem(
                    text = { Text(stringResource(if (timer.enabled) R.string.routines_deactivate else R.string.routines_activate)) },
                    leadingIcon = { Icon(painterResource(if (timer.enabled) R.drawable.ic_event_busy else R.drawable.ic_event_repeat), null) },
                    onClick = {
                        showsMenu = false
                        onToggleEnabled()
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.common_delete)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_delete), null) },
                colors = MenuDefaults.itemColors(
                    textColor = MaterialTheme.colorScheme.error,
                    leadingIconColor = MaterialTheme.colorScheme.error,
                ),
                onClick = {
                    showsMenu = false
                    onDelete()
                },
            )
        }
    }
}
