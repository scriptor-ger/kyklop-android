// Edits the robot's Do Not Disturb period.
// iOS counterpart: Optionen/DoNotDisturbView.swift.

package de.moritzclauss.kyklop.optionen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.ConnectionUnavailableView
import de.moritzclauss.kyklop.main.DoNotDisturbConfiguration
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.SectionFooter
import de.moritzclauss.kyklop.main.TimeSelectionDialog
import de.moritzclauss.kyklop.main.UiText
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.delay

/** Which time is currently being picked in the dialog. */
private enum class DoNotDisturbBoundary { Start, End }

/**
 * Content for [RobotOptionDetailView]. Changes are collected briefly and then applied so that quick toggling
 * does not send every intermediate state to the robot.
 */
@Composable
fun DoNotDisturbSections(connection: RobotConnection, explanation: String?) {
    var draft by remember { mutableStateOf<DoNotDisturbConfiguration?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var editedBoundary by remember { mutableStateOf<DoNotDisturbBoundary?>(null) }

    /** Loads the period from the robot into the draft. */
    suspend fun load() {
        isLoading = true
        connection.refreshDoNotDisturb()
        draft = connection.doNotDisturb
        isLoading = false
    }

    LaunchedEffect(connection) { load() }
    LaunchedEffect(draft) {
        val current = draft ?: return@LaunchedEffect
        if (current == connection.doNotDisturb) return@LaunchedEffect
        delay(600)
        connection.setDoNotDisturb(current)
    }

    val configuration = draft
    when {
        configuration != null -> Column {
            ListItem(
                trailingContent = { Switch(checked = configuration.enabled, onCheckedChange = null) },
                modifier = Modifier.clickable(role = Role.Switch) { draft = configuration.copy(enabled = !configuration.enabled) },
            ) { Text(stringResource(R.string.robot_option_doNotDisturb)) }
            explanation?.let { SectionFooter(it) }

            if (configuration.enabled) {
                TimeRow(stringResource(R.string.robot_option_doNotDisturb_start), configuration.start) {
                    editedBoundary = DoNotDisturbBoundary.Start
                }
                TimeRow(stringResource(R.string.robot_option_doNotDisturb_end), configuration.end) {
                    editedBoundary = DoNotDisturbBoundary.End
                }
                // A period spanning midnight is the normal case, not an input error. In addition, a note that
                // Valetudo stores UTC and the time shifts when daylight saving time changes.
                val overnight = if (configuration.endsNextDay) stringResource(R.string.robot_option_doNotDisturb_overnight) else null
                SectionFooter(listOfNotNull(overnight, stringResource(R.string.common_utcHint)).joinToString(" "))
            }
        }
        isLoading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else -> ConnectionUnavailableView(
            message = UiText.Resource(R.string.robot_option_doNotDisturb_loadFailed),
            fullScreen = false,
            retry = { load() },
        )
    }

    val boundary = editedBoundary
    if (configuration != null && boundary != null) {
        val time = if (boundary == DoNotDisturbBoundary.Start) configuration.start else configuration.end
        TimeSelectionDialog(
            title = stringResource(
                if (boundary == DoNotDisturbBoundary.Start) R.string.robot_option_doNotDisturb_start else R.string.robot_option_doNotDisturb_end,
            ),
            hour = time.hour,
            minute = time.minute,
            onConfirm = { hour, minute ->
                editedBoundary = null
                val selected = DoNotDisturbConfiguration.Time(hour, minute)
                draft = if (boundary == DoNotDisturbBoundary.Start) configuration.copy(start = selected) else configuration.copy(end = selected)
            },
            onDismiss = { editedBoundary = null },
        )
    }
}

/** Row with a title and a time that opens the time picker. */
@Composable
private fun TimeRow(title: String, time: DoNotDisturbConfiguration.Time, onClick: () -> Unit) {
    ListItem(
        trailingContent = {
            Text(
                DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(LocalTime.of(time.hour, time.minute)),
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        modifier = Modifier.clickable(onClick = onClick),
    ) { Text(title) }
}
