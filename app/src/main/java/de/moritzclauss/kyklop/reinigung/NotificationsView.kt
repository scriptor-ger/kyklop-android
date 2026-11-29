// Shows the robot's notifications. A sheet in iOS, a separate screen on Android.
// iOS counterpart: Reinigung/NotificationsView.swift.

package de.moritzclauss.kyklop.reinigung

import android.content.res.Resources
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.DestructiveConfirmation
import de.moritzclauss.kyklop.main.EmptyState
import de.moritzclauss.kyklop.main.SwipeToDeleteBox
import de.moritzclauss.kyklop.main.KyklopScreen
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.RobotDefaultsKey
import de.moritzclauss.kyklop.main.RobotEvent
import de.moritzclauss.kyklop.main.ValetudoDisplayText
import de.moritzclauss.kyklop.main.asString
import de.moritzclauss.kyklop.main.rememberStoredIDSet
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

/**
 * Lists Valetudo events. Read and deleted state is kept only in the app; deleting does not remove the event
 * on the robot.
 */
@Composable
fun NotificationsView(connection: RobotConnection, onBack: () -> Unit) {
    val readKeys = rememberStoredIDSet(RobotDefaultsKey.ReadEvents)
    val dismissedKeys = rememberStoredIDSet(RobotDefaultsKey.DismissedEvents)
    var eventIDPendingDeletion by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val events = connection.events.filter { it.id !in dismissedKeys.value }

    LaunchedEffect(connection) { connection.refreshEvents() }

    KyklopScreen(
        title = stringResource(R.string.notifications_title),
        onBack = onBack,
        actions = {
            IconButton(onClick = { scope.launch { connection.refreshEvents() } }, enabled = !connection.isLoadingEvents) {
                Icon(painterResource(R.drawable.ic_refresh), contentDescription = stringResource(R.string.common_refresh))
            }
        },
    ) { padding ->
        val errorMessage = connection.eventsErrorMessage
        when {
            connection.isLoadingEvents && events.isEmpty() ->
                Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            errorMessage != null -> EmptyState(
                title = stringResource(R.string.notifications_loadError_title),
                icon = R.drawable.ic_warning,
                message = errorMessage.asString(),
                modifier = Modifier.padding(padding),
            )
            events.isEmpty() ->
                EmptyState(stringResource(R.string.notifications_empty_title), R.drawable.ic_notifications_off, Modifier.padding(padding))
            else -> RefreshableList(onRefresh = connection::refreshEvents, modifier = Modifier.padding(padding)) {
                items(events, key = { it.id }) { event ->
                    NotificationRow(
                        event = event,
                        isRead = event.id in readKeys.value,
                        onRead = { readKeys.insert(event.id) },
                        onDelete = { eventIDPendingDeletion = event.id },
                    )
                }
            }
        }
    }

    eventIDPendingDeletion?.let { id ->
        DestructiveConfirmation(
            title = stringResource(R.string.notifications_delete_confirmation_title),
            message = stringResource(R.string.notifications_delete_confirmation_message),
            confirmTitle = stringResource(R.string.common_delete),
            onConfirm = { dismissedKeys.insert(id) },
            onDismiss = { eventIDPendingDeletion = null },
        )
    }
}

/** Row of a notification. Swiping left asks for deletion. */
@Composable
private fun NotificationRow(event: RobotEvent, isRead: Boolean, onRead: () -> Unit, onDelete: () -> Unit) {
    val resources = LocalResources.current
    val stateText = stringResource(if (isRead) R.string.notifications_read else R.string.notifications_unread)
    SwipeToDeleteBox(onDelete = onDelete) {
        ListItem(
            modifier = Modifier
                .clickable(onClick = onRead)
                .semantics { stateDescription = stateText },
            leadingContent = {
                Icon(
                    painterResource(if (isRead) R.drawable.ic_notifications else R.drawable.ic_notifications_fill1),
                    contentDescription = null,
                    tint = if (isRead) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            },
            supportingContent = event.date?.let { date ->
                {
                    Text(
                        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                            .withZone(ZoneId.systemDefault())
                            .format(date),
                    )
                }
            },
        ) {
                Text(notificationText(resources, event), fontWeight = if (isRead) FontWeight.Normal else FontWeight.SemiBold)
            }
    }
}

/**
 * Localized text for the known Valetudo event classes; unknown events fall back to the text fields Valetudo
 * sends, then to the class name.
 */
private fun notificationText(resources: Resources, event: RobotEvent): String = when (event.kind) {
    "ConsumableDepletedValetudoEvent" -> resources.getString(
        R.string.notifications_event_consumableDepleted,
        ValetudoDisplayText.consumableTitle(resources, event.type ?: "", event.subType),
    )
    "ErrorStateValetudoEvent" -> resources.getString(
        R.string.notifications_event_error,
        event.message ?: resources.getString(R.string.notifications_event_unknownError),
    )
    "PendingMapChangeValetudoEvent" -> resources.getString(R.string.notifications_event_pendingMapChange)
    "DustBinFullValetudoEvent" -> resources.getString(R.string.notifications_event_dustBinFull)
    "MopAttachmentReminderValetudoEvent" -> resources.getString(R.string.notifications_event_mopAttached)
    "ValetudoUpdatedValetudoEvent" -> resources.getString(
        R.string.notifications_event_valetudoUpdated,
        event.previousVersion ?: "–",
        event.newVersion ?: "–",
    )
    "ValetudoRuntimeErrorValetudoEvent" ->
        event.description ?: event.reason ?: event.message ?: resources.getString(R.string.notifications_event_runtimeError)
    else -> event.message ?: event.description ?: event.reason ?: event.kind
}
