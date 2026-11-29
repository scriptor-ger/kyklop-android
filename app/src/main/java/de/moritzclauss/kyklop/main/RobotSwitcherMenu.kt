// Menu in the top bar of the tab root pages: switches the active robot or sets up another one.
// iOS counterpart: Main/RobotSwitcherMenu.swift.

package de.moritzclauss.kyklop.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import de.moritzclauss.kyklop.R
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Lists all saved robots with their host and offers adding a new one. */
@Composable
fun RobotSwitcherMenu(connection: RobotConnection) {
    val store = LocalRobotStore.current
    var expanded by remember { mutableStateOf(false) }
    val robotsTitle = stringResource(R.string.robots_title)
    val currentTitle = connection.robotTitle.asString()

    Box {
        // Regular action at the far right of the top bar, like the account switcher in Google apps.
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier.semantics {
                contentDescription = robotsTitle
                stateDescription = currentTitle
            },
        ) {
            Icon(painterResource(R.drawable.ic_kyklop_robot), contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            store.robots.forEach { robot ->
                val title = if (robot.id == connection.robotID) currentTitle else store.title(robot).asString()
                DropdownMenuItem(
                    // The address distinguishes robots of the same model without a custom name.
                    text = {
                        Column {
                            Text(title)
                            Text(
                                robot.address.toHttpUrlOrNull()?.host ?: robot.address,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    leadingIcon = { RadioButton(selected = robot.id == store.selectedRobotID, onClick = null) },
                    onClick = {
                        expanded = false
                        store.select(robot.id)
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.robots_add)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                onClick = {
                    expanded = false
                    store.isAddingRobot = true
                },
            )
        }
    }
}
