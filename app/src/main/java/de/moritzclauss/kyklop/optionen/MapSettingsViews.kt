// Map-related settings under Options › Map: how the map is shown in the app, plus rarely used Valetudo
// actions (mapping pass, map reset).
// iOS counterpart: Optionen/MapSettingsViews.swift.

package de.moritzclauss.kyklop.optionen

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.karte.MapDisplayKeys
import de.moritzclauss.kyklop.main.DestructiveConfirmation
import de.moritzclauss.kyklop.main.KyklopScreen
import de.moritzclauss.kyklop.main.LocalAppDefaults
import de.moritzclauss.kyklop.main.MenuOptionRow
import de.moritzclauss.kyklop.main.OptionRow
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.RobotDefaultsKey
import de.moritzclauss.kyklop.main.SectionFooter
import de.moritzclauss.kyklop.main.SectionHeader
import de.moritzclauss.kyklop.reinigung.RefreshableList
import kotlinx.coroutines.launch

/** Capabilities that fill the "Valetudo Options" section. */
val MAP_ACTION_CAPABILITIES = setOf("MappingPassCapability", "MapResetCapability")

/**
 * Map options: first the display in the app, below that the Valetudo actions that affect the robot's map as a
 * whole. Symbol size and room labels apply to all robots, the rotation only to the active one, because every
 * home is oriented differently.
 */
@Composable
fun RobotMapView(connection: RobotConnection, onBack: () -> Unit) {
    val defaults = LocalAppDefaults.current
    val scope = rememberCoroutineScope()
    var showsResetConfirmation by remember { mutableStateOf(false) }
    val capabilities = connection.controls.capabilities
    val rotationKey = RobotDefaultsKey.MapRotation.keyForActiveRobot(defaults)
    val enlargesRobot = defaults.bool(MapDisplayKeys.ENLARGES_ROBOT)
    val showsRoomSymbols = defaults.bool(MapDisplayKeys.SHOWS_ROOM_SYMBOLS, default = true)
    val rotation = defaults.int(rotationKey) ?: 0

    KyklopScreen(title = stringResource(R.string.robot_options_map), onBack = onBack) { padding ->
        RefreshableList(onRefresh = connection::refresh, modifier = Modifier.padding(padding)) {
            item { SectionHeader(stringResource(R.string.map_display_title)) }
            item {
                val normal = stringResource(R.string.map_editor_display_robotSymbol_normal)
                val large = stringResource(R.string.map_editor_display_robotSymbol_large)
                MenuOptionRow(
                    title = stringResource(R.string.map_editor_display_robotSymbol),
                    icon = R.drawable.ic_vacuum_2,
                    valueText = if (enlargesRobot) large else normal,
                    options = listOf(normal to false, large to true),
                    selection = enlargesRobot,
                    onSelect = { defaults.setBool(MapDisplayKeys.ENLARGES_ROBOT, it) },
                )
            }
            item {
                val names = stringResource(R.string.map_editor_display_rooms_names)
                val symbols = stringResource(R.string.map_editor_display_rooms_symbols)
                MenuOptionRow(
                    title = stringResource(R.string.map_editor_display_rooms),
                    icon = R.drawable.ic_category,
                    valueText = if (showsRoomSymbols) symbols else names,
                    options = listOf(names to false, symbols to true),
                    selection = showsRoomSymbols,
                    onSelect = { defaults.setBool(MapDisplayKeys.SHOWS_ROOM_SYMBOLS, it) },
                )
            }
            item {
                MenuOptionRow(
                    title = stringResource(R.string.map_editor_display_rotation),
                    icon = R.drawable.ic_autorenew,
                    valueText = "$rotation°",
                    options = listOf(0, 90, 180, 270).map { "$it°" to it },
                    selection = rotation,
                    onSelect = { defaults.setInt(rotationKey, it) },
                )
            }

            if (capabilities.any { it in MAP_ACTION_CAPABILITIES }) {
                item { SectionHeader(stringResource(R.string.map_valetudoOptions_section)) }
                if ("MappingPassCapability" in capabilities) {
                    item {
                        OptionRow(
                            title = stringResource(R.string.map_mappingPass_start),
                            icon = R.drawable.ic_map_fill1,
                            enabled = !connection.isSendingCommand,
                            onClick = { scope.launch { connection.perform("start_mapping", "MappingPassCapability") } },
                        )
                    }
                }
                if ("MapResetCapability" in capabilities) {
                    item {
                        OptionRow(
                            title = stringResource(R.string.map_reset_action),
                            icon = R.drawable.ic_delete,
                            tint = MaterialTheme.colorScheme.error,
                            enabled = !connection.isSendingCommand,
                            onClick = { showsResetConfirmation = true },
                        )
                    }
                }
                if ("MappingPassCapability" in capabilities) {
                    item { SectionFooter(stringResource(R.string.map_mappingPass_description)) }
                }
            }
        }
    }

    if (showsResetConfirmation) {
        DestructiveConfirmation(
            title = stringResource(R.string.map_reset_confirmation_title),
            message = stringResource(R.string.map_reset_confirmation_message),
            confirmTitle = stringResource(R.string.map_reset_action),
            onConfirm = { scope.launch { connection.resetMap() } },
            onDismiss = { showsResetConfirmation = false },
        )
    }
}
