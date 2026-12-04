// Lists the robot options offered by the connected Valetudo robot.
// iOS counterpart: Optionen/RobotOptionsView.swift.

package de.moritzclauss.kyklop.optionen

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.CompactActionButton
import de.moritzclauss.kyklop.main.EmptyState
import de.moritzclauss.kyklop.main.FavoriteActions
import de.moritzclauss.kyklop.main.KyklopScreen
import de.moritzclauss.kyklop.main.MenuOptionRow
import de.moritzclauss.kyklop.main.OptionRow
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.RobotDefaultsKey
import de.moritzclauss.kyklop.main.RobotOptionValue
import de.moritzclauss.kyklop.main.SectionFooter
import de.moritzclauss.kyklop.main.ValetudoDisplayText
import de.moritzclauss.kyklop.main.ValetudoValueCategory
import de.moritzclauss.kyklop.main.rememberStoredIDSet
import de.moritzclauss.kyklop.main.toggled
import de.moritzclauss.kyklop.reinigung.RefreshableList
import de.moritzclauss.kyklop.reinigung.formatPercent
import java.text.Collator
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Category under which an option appears in the Options tab. */
enum class RobotOptionCategory(@StringRes val title: Int, @DrawableRes val icon: Int) {
    General(R.string.robot_options_category_general, R.drawable.ic_settings_fill1),
    Behavior(R.string.robot_options_category_behavior, R.drawable.ic_route),
    Perception(R.string.robot_options_category_perception, R.drawable.ic_sensors),
    Dock(R.string.robot_options_category_dock, R.drawable.ic_home_fill1),
    Misc(R.string.robot_options_category_misc, R.drawable.ic_more_horiz_fill1),
}

/** A robot setting backed by a Valetudo capability; `id` is the capability name. */
data class RobotOption(
    val id: String,
    @StringRes val title: Int,
    @DrawableRes val icon: Int,
    val kind: Kind,
    val category: RobotOptionCategory = RobotOptionCategory.General,
    @StringRes val explanation: Int? = null,
    /** For unknown capabilities: a title derived from the capability name. */
    val fallbackTitle: String? = null,
) {
    /** How the option is controlled. */
    sealed interface Kind {
        /** On/off switch backed by the `enabled` field. */
        data object Toggle : Kind
        /** The allowed values are provided by [RobotConnection.selectionOptionValues]. */
        data class Selection(val field: String) : Kind
        /** One-off action without a queryable state. */
        data class Trigger(val action: String) : Kind
        /** Speaker volume from 0 to 100. */
        data object Volume : Kind
        /** Option with its own detail view or a note pointing to the Valetudo web interface. */
        data object Misc : Kind
    }

    /** Field in the capability's state that holds the current value. */
    val valueField: String?
        get() = when (kind) {
            Kind.Toggle -> "enabled"
            is Kind.Selection -> kind.field
            Kind.Volume -> "value"
            is Kind.Trigger, Kind.Misc -> null
        }

    /** Localized title, or the fallback title for unknown capabilities. */
    fun title(resources: Resources): String = fallbackTitle ?: resources.getString(title)

    /**
     * Runs a trigger and reports whether Valetudo accepted the command. Triggers such as locate or speaker
     * test have no queryable state, so nothing is reloaded afterwards.
     */
    suspend fun runTrigger(action: String, connection: RobotConnection): Boolean {
        connection.perform(action, id)
        return connection.commandErrorMessage == null
    }

    companion object {
        val LOCATE = RobotOption(
            id = "LocateCapability",
            title = R.string.robot_locate,
            icon = R.drawable.ic_location_on_fill1,
            kind = Kind.Trigger("locate"),
            explanation = R.string.robot_option_locate_explanation,
        )
    }
}

/** Mapping of Valetudo capabilities to options; counterpart of the static functions in iOS. */
object RobotOptions {
    /** Capabilities the app presents as robot options. */
    val optionCapabilities = setOf(
        "AutoEmptyDockAutoEmptyIntervalControlCapability",
        "AutoEmptyDockAutoEmptyDurationControlCapability",
        "CameraLightControlCapability",
        "CarpetModeControlCapability",
        "CarpetSensorModeControlCapability",
        "CleanRouteControlCapability",
        "CollisionAvoidantNavigationControlCapability",
        "DoNotDisturbCapability",
        "FloorMaterialDirectionAwareNavigationControlCapability",
        "KeyLockCapability",
        "MopDockMopAutoDryingControlCapability",
        "MopDockMopDryingTimeControlCapability",
        "MopDockMopWashTemperatureControlCapability",
        "MopExtensionControlCapability",
        "MopExtensionFurnitureLegHandlingControlCapability",
        "MopTwistControlCapability",
        "ObstacleAvoidanceControlCapability",
        "PetObstacleAvoidanceControlCapability",
        "PersistentMapControlCapability",
        "SpeakerTestCapability",
        "SpeakerVolumeControlCapability",
        "VoicePackManagementCapability",
    )

    /** "Locate Robot", if the robot supports it. */
    fun locate(connection: RobotConnection): List<RobotOption> =
        if (RobotOption.LOCATE.id in connection.controls.capabilities) listOf(RobotOption.LOCATE) else emptyList()

    /** All options of the robot, with "Locate Robot" first. */
    fun available(connection: RobotConnection): List<RobotOption> =
        locate(connection) + connection.controls.capabilities.filter { it in optionCapabilities }.map { option(it) }

    /** Builds the option for a capability. */
    fun option(capability: String) = RobotOption(
        id = capability,
        title = title(capability) ?: R.string.common_option,
        icon = image(capability),
        kind = kind(capability),
        category = category(capability),
        explanation = explanation(capability),
        fallbackTitle = if (title(capability) == null) capability.replace("ControlCapability", "").replace("Capability", "") else null,
    )

    /** Category of a capability in the Options tab. */
    fun category(capability: String) = when (capability) {
        "KeyLockCapability" -> RobotOptionCategory.General
        "CollisionAvoidantNavigationControlCapability",
        "CleanRouteControlCapability",
        "FloorMaterialDirectionAwareNavigationControlCapability",
        "CarpetModeControlCapability",
        "CarpetSensorModeControlCapability",
        "MopExtensionControlCapability",
        "MopExtensionFurnitureLegHandlingControlCapability",
        "MopTwistControlCapability",
        "PersistentMapControlCapability",
        -> RobotOptionCategory.Behavior
        "ObstacleAvoidanceControlCapability",
        "PetObstacleAvoidanceControlCapability",
        "CameraLightControlCapability",
        -> RobotOptionCategory.Perception
        "AutoEmptyDockAutoEmptyIntervalControlCapability",
        "AutoEmptyDockAutoEmptyDurationControlCapability",
        "MopDockMopAutoDryingControlCapability",
        "MopDockMopDryingTimeControlCapability",
        "MopDockMopWashTemperatureControlCapability",
        -> RobotOptionCategory.Dock
        else -> RobotOptionCategory.Misc
    }

    /** Explanation shown below an option; `null` if none is needed. */
    @StringRes
    fun explanation(capability: String): Int? = when (capability) {
        "AutoEmptyDockAutoEmptyIntervalControlCapability" -> R.string.robot_option_autoEmpty_explanation
        "AutoEmptyDockAutoEmptyDurationControlCapability" -> R.string.robot_option_autoEmptyDuration_explanation
        "CameraLightControlCapability" -> R.string.robot_option_cameraLight_explanation
        "CarpetModeControlCapability" -> R.string.robot_option_carpetMode_explanation
        "CarpetSensorModeControlCapability" -> R.string.robot_option_carpetSensor_explanation
        "CleanRouteControlCapability" -> R.string.robot_option_cleanRoute_explanation
        "CollisionAvoidantNavigationControlCapability" -> R.string.robot_option_collisionAvoidance_explanation
        "DoNotDisturbCapability" -> R.string.robot_option_doNotDisturb_explanation
        "FloorMaterialDirectionAwareNavigationControlCapability" -> R.string.robot_option_materialAlignedNavigation_explanation
        "KeyLockCapability" -> R.string.robot_option_keyLock_explanation
        "MopDockMopAutoDryingControlCapability" -> R.string.robot_option_autoDrying_explanation
        "MopDockMopDryingTimeControlCapability" -> R.string.robot_option_dryingTime_explanation
        "MopDockMopWashTemperatureControlCapability" -> R.string.robot_option_washTemperature_explanation
        "MopExtensionControlCapability" -> R.string.robot_option_mopExtension_explanation
        "MopExtensionFurnitureLegHandlingControlCapability" -> R.string.robot_option_furnitureLegs_explanation
        "MopTwistControlCapability" -> R.string.robot_option_mopTwist_explanation
        "ObstacleAvoidanceControlCapability" -> R.string.robot_option_obstacleAvoidance_explanation
        "PetObstacleAvoidanceControlCapability" -> R.string.robot_option_petObstacleAvoidance_explanation
        "PersistentMapControlCapability" -> R.string.robot_option_persistentMap_explanation
        "SpeakerTestCapability" -> R.string.robot_option_speakerTest_explanation
        "SpeakerVolumeControlCapability" -> R.string.robot_option_speakerVolume_explanation
        "VoicePackManagementCapability" -> R.string.robot_option_voicePack_explanation
        else -> null
    }

    /** Title of a known capability; `null` for unknown ones. */
    @StringRes
    fun title(capability: String): Int? = when (capability) {
        "AutoEmptyDockAutoEmptyIntervalControlCapability" -> R.string.robot_option_autoEmpty
        "AutoEmptyDockAutoEmptyDurationControlCapability" -> R.string.robot_option_autoEmptyDuration
        "CameraLightControlCapability" -> R.string.robot_option_cameraLight
        "CarpetModeControlCapability" -> R.string.robot_option_carpetMode
        "CarpetSensorModeControlCapability" -> R.string.robot_option_carpetSensor
        "CleanRouteControlCapability" -> R.string.robot_option_cleanRoute
        "CollisionAvoidantNavigationControlCapability" -> R.string.robot_option_collisionAvoidance
        "DoNotDisturbCapability" -> R.string.robot_option_doNotDisturb
        "FloorMaterialDirectionAwareNavigationControlCapability" -> R.string.robot_option_materialAlignedNavigation
        "KeyLockCapability" -> R.string.robot_option_keyLock
        "MopDockMopAutoDryingControlCapability" -> R.string.robot_option_autoDrying
        "MopDockMopDryingTimeControlCapability" -> R.string.robot_option_dryingTime
        "MopDockMopWashTemperatureControlCapability" -> R.string.robot_option_washTemperature
        "MopExtensionControlCapability" -> R.string.robot_option_mopExtension
        "MopExtensionFurnitureLegHandlingControlCapability" -> R.string.robot_option_furnitureLegs
        "MopTwistControlCapability" -> R.string.robot_option_mopTwist
        "ObstacleAvoidanceControlCapability" -> R.string.robot_option_obstacleAvoidance
        "PetObstacleAvoidanceControlCapability" -> R.string.robot_option_petObstacleAvoidance
        "PersistentMapControlCapability" -> R.string.robot_option_persistentMap
        "SpeakerTestCapability" -> R.string.robot_option_speakerTest
        "SpeakerVolumeControlCapability" -> R.string.robot_option_speakerVolume
        "VoicePackManagementCapability" -> R.string.robot_option_voicePack
        else -> null
    }

    /** Symbol of a capability. */
    @DrawableRes
    fun image(capability: String): Int = when (capability) {
        "AutoEmptyDockAutoEmptyIntervalControlCapability" -> R.drawable.ic_delete_sweep
        "AutoEmptyDockAutoEmptyDurationControlCapability" -> R.drawable.ic_hourglass
        "CameraLightControlCapability" -> R.drawable.ic_flashlight_on
        "CarpetModeControlCapability", "CarpetSensorModeControlCapability" -> R.drawable.ic_grid_on
        "CleanRouteControlCapability" -> R.drawable.ic_route
        "CollisionAvoidantNavigationControlCapability" -> R.drawable.ic_warning
        "DoNotDisturbCapability" -> R.drawable.ic_notifications_off
        "FloorMaterialDirectionAwareNavigationControlCapability" -> R.drawable.ic_alt_route
        "KeyLockCapability" -> R.drawable.ic_lock
        "MopDockMopAutoDryingControlCapability" -> R.drawable.ic_heat
        "MopDockMopDryingTimeControlCapability" -> R.drawable.ic_av_timer
        "MopDockMopWashTemperatureControlCapability" -> R.drawable.ic_thermostat
        "MopExtensionControlCapability" -> R.drawable.ic_water_drop_fill1
        "MopExtensionFurnitureLegHandlingControlCapability" -> R.drawable.ic_table_restaurant
        "MopTwistControlCapability" -> R.drawable.ic_autorenew
        "ObstacleAvoidanceControlCapability" -> R.drawable.ic_footprint
        "PetObstacleAvoidanceControlCapability" -> R.drawable.ic_pets
        "PersistentMapControlCapability" -> R.drawable.ic_map
        "SpeakerTestCapability" -> R.drawable.ic_volume_up
        "SpeakerVolumeControlCapability" -> R.drawable.ic_speaker
        "VoicePackManagementCapability" -> R.drawable.ic_graphic_eq
        else -> R.drawable.ic_tune
    }

    /** How a capability is controlled. */
    fun kind(capability: String): RobotOption.Kind = when (capability) {
        "AutoEmptyDockAutoEmptyIntervalControlCapability" -> RobotOption.Kind.Selection("interval")
        "AutoEmptyDockAutoEmptyDurationControlCapability", "MopDockMopDryingTimeControlCapability" ->
            RobotOption.Kind.Selection("duration")
        "CarpetSensorModeControlCapability" -> RobotOption.Kind.Selection("mode")
        "CleanRouteControlCapability" -> RobotOption.Kind.Selection("route")
        "MopDockMopWashTemperatureControlCapability" -> RobotOption.Kind.Selection("temperature")
        "SpeakerTestCapability" -> RobotOption.Kind.Trigger("play_test_sound")
        "SpeakerVolumeControlCapability" -> RobotOption.Kind.Volume
        "DoNotDisturbCapability", "VoicePackManagementCapability" -> RobotOption.Kind.Misc
        else -> RobotOption.Kind.Toggle
    }

    /** Display text for an option value; volume is reported from 0 to 100. */
    fun displayText(resources: Resources, value: RobotOptionValue, option: RobotOption): String {
        if (option.kind == RobotOption.Kind.Volume) value.doubleValue?.let { return formatPercent(it / 100) }
        if (option.id == "CarpetSensorModeControlCapability") {
            return ValetudoDisplayText.text(resources, value.rawValue, ValetudoValueCategory.CarpetSensorMode)
        }
        if (option.id == "MopDockMopDryingTimeControlCapability") return dryingTimeText(resources, value.rawValue)
        if (option.id == "AutoEmptyDockAutoEmptyDurationControlCapability" && value.rawValue == "auto") {
            return resources.getString(R.string.robot_option_autoEmptyDuration_auto)
        }
        return ValetudoQuirkText.option(resources, value.rawValue)
    }

    /** Drying times such as `3h` are formatted for the current locale; `cold` and `quiet` are drying modes. */
    private fun dryingTimeText(resources: Resources, rawValue: String): String {
        val hours = rawValue.removeSuffix("h").takeIf { rawValue.endsWith("h") }?.toIntOrNull()
        return when {
            rawValue == "cold" -> resources.getString(R.string.robot_option_dryingTime_cold)
            rawValue == "quiet" -> resources.getString(R.string.robot_option_dryingTime_quiet)
            hours != null -> ValetudoDisplayText.hours(hours)
            else -> ValetudoQuirkText.option(resources, rawValue)
        }
    }

    /**
     * Dock options related to each other stay together, each switch followed by its setting; all other options
     * are sorted by title.
     */
    private val dockOptionOrder = listOf(
        "AutoEmptyDockAutoEmptyIntervalControlCapability",
        "AutoEmptyDockAutoEmptyDurationControlCapability",
        "MopDockMopWashTemperatureControlCapability",
        "MopDockMopAutoDryingControlCapability",
        "MopDockMopDryingTimeControlCapability",
    )

    /** Position in [dockOptionOrder]; options outside it come afterwards. */
    fun dockOrder(option: RobotOption): Int = dockOptionOrder.indexOf(option.id).let { if (it < 0) dockOptionOrder.size else it }

    /**
     * Current value of an option as text; `null` if the option has no value field or it is not loaded yet.
     */
    fun displayValue(resources: Resources, connection: RobotConnection, option: RobotOption): String? {
        val field = option.valueField ?: return null
        val value = connection.robotOptionStates[option.id]?.get(field) ?: return null
        return displayText(resources, value, option)
    }
}

/** All supported options of one category; options can be marked as favorites. */
@Composable
fun RobotOptionsView(
    connection: RobotConnection,
    category: RobotOptionCategory,
    onOpenDetail: (RobotOption) -> Unit,
    onBack: () -> Unit,
) {
    val resources = LocalResources.current
    val collator = remember { Collator.getInstance() }
    val options = (if (category == RobotOptionCategory.General) RobotOptions.locate(connection) else emptyList()) +
        connection.controls.capabilities
            .filter { it in RobotOptions.optionCapabilities && RobotOptions.category(it) == category }
            .map { RobotOptions.option(it) }
            .sortedWith(
                compareBy<RobotOption> { RobotOptions.dockOrder(it) }
                    .thenComparator { first, second -> collator.compare(first.title(resources), second.title(resources)) },
            )
    val readableOptionIDs = options.filter { it.id != RobotOption.LOCATE.id }.map { it.id }
    val selectionOptionIDs = options.filter { it.kind is RobotOption.Kind.Selection }.map { it.id }
    val favorites = rememberStoredIDSet(RobotDefaultsKey.FavoriteRobotOptions)

    LaunchedEffect(connection, category) {
        connection.refreshRobotOptions(readableOptionIDs)
    }

    KyklopScreen(title = stringResource(category.title), onBack = onBack) { padding ->
        if (options.isEmpty()) {
            EmptyState(stringResource(R.string.robot_options_empty_title), R.drawable.ic_tune, Modifier.padding(padding))
            return@KyklopScreen
        }
        RefreshableList(
            onRefresh = {
                connection.refresh()
                connection.refreshSelectionOptionValues(selectionOptionIDs)
                connection.refreshRobotOptions(readableOptionIDs)
            },
            modifier = Modifier.padding(padding),
        ) {
            items(options, key = { it.id }) { option ->
                val isFavorite = option.id in favorites.value
                FavoriteActions(isFavorite, onToggle = { favorites.value = favorites.value.toggled(option.id) }) { onLongClick ->
                    RobotOptionRow(connection, option, onOpenDetail, onLongClick, showsFavoriteBadge = isFavorite)
                }
            }
            item { SectionFooter(stringResource(R.string.robot_options_favoriteHint_android)) }
        }
    }
}

/** Row of an option depending on its kind: switch, picker, trigger or link to the detail view. */
@Composable
fun RobotOptionRow(
    connection: RobotConnection,
    option: RobotOption,
    onOpenDetail: (RobotOption) -> Unit,
    onLongClick: (() -> Unit)?,
    showsFavoriteBadge: Boolean,
) {
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var isExecuting by remember { mutableStateOf(false) }
    val title = option.title(resources)
    val explanation = option.explanation?.let { stringResource(it) }

    when (val kind = option.kind) {
        RobotOption.Kind.Toggle -> {
            LaunchedEffect(option.id) { connection.refreshRobotOptions(listOf(option.id)) }
            val isEnabled = connection.robotOptionStates[option.id]?.get("enabled")?.rawValue == "true"
            fun setEnabled(enabled: Boolean) = scope.launch {
                isExecuting = true
                connection.perform(if (enabled) "enable" else "disable", option.id)
                if (connection.commandErrorMessage == null) connection.refreshRobotOptions(listOf(option.id))
                isExecuting = false
            }
            OptionRow(
                title = title,
                subtitle = explanation,
                icon = option.icon,
                onClick = { setEnabled(!isEnabled) },
                onLongClick = onLongClick,
                enabled = !isExecuting,
                showsFavoriteBadge = showsFavoriteBadge,
                trailing = { Switch(checked = isEnabled, onCheckedChange = null, enabled = !isExecuting) },
            )
        }
        is RobotOption.Kind.Selection -> {
            LaunchedEffect(option.id) {
                coroutineScope {
                    launch { connection.refreshSelectionOptionValues(listOf(option.id)) }
                    launch { connection.refreshRobotOptions(listOf(option.id)) }
                }
            }
            val values = connection.selectionOptionValues[option.id].orEmpty()
            val current = connection.robotOptionStates[option.id]?.get(kind.field)?.rawValue?.takeIf { it in values }
            MenuOptionRow(
                title = title,
                subtitle = explanation,
                icon = option.icon,
                valueText = current?.let { RobotOptions.displayText(resources, RobotOptionValue.StringValue(it), option) } ?: "",
                options = values.map { RobotOptions.displayText(resources, RobotOptionValue.StringValue(it), option) to it },
                selection = current,
                onSelect = { value ->
                    if (value != null && value != current) {
                        scope.launch {
                            isExecuting = true
                            connection.setRobotOption(option.id, kind.field, value)
                            isExecuting = false
                        }
                    }
                },
                enabled = !isExecuting,
                onLongClick = onLongClick,
                showsFavoriteBadge = showsFavoriteBadge,
            )
        }
        is RobotOption.Kind.Trigger -> OptionRow(
            title = title,
            subtitle = explanation,
            icon = option.icon,
            onLongClick = onLongClick,
            showsFavoriteBadge = showsFavoriteBadge,
            trailing = {
                CompactActionButton(R.drawable.ic_play_arrow_fill1, title) { option.runTrigger(kind.action, connection) }
            },
        )
        RobotOption.Kind.Volume, RobotOption.Kind.Misc -> {
            val value = RobotOptions.displayValue(resources, connection, option)
            OptionRow(
                title = title,
                subtitle = explanation,
                icon = option.icon,
                onClick = { onOpenDetail(option) },
                onLongClick = onLongClick,
                navigates = true,
                showsFavoriteBadge = showsFavoriteBadge,
                trailing = value?.let { { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
            )
        }
    }
}

/**
 * Note for options the app intentionally does not implement itself, with a link to the Valetudo web
 * interface.
 */
@Composable
fun UnsupportedRobotOptionCard(address: String) {
    val uriHandler = LocalUriHandler.current
    val trimmed = address.trim()
    val valetudoURL = (if (trimmed.contains("://")) trimmed else "http://$trimmed").toHttpUrlOrNull()
        // Never pass credentials from older addresses on to the browser.
        ?.newBuilder()?.username("")?.password("")?.fragment("/options/robot/system")?.build()?.toString()
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.robot_option_voicePack_unsupported_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(stringResource(R.string.robot_option_voicePack_unsupported_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (valetudoURL != null) {
            TextButton(onClick = { uriHandler.openUri(valetudoURL) }) {
                Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text(stringResource(R.string.robot_option_voicePack_openValetudo))
            }
        }
    }
}

/** Detail view of an option with its explanation and control. */
@Composable
fun RobotOptionDetailView(connection: RobotConnection, option: RobotOption, onBack: () -> Unit) {
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val volume = remember { SliderState(50f, 0, 0f..100f) }
    var isExecuting by remember { mutableStateOf(false) }

    LaunchedEffect(option.id) {
        if (option.valueField == null) return@LaunchedEffect
        connection.refreshRobotOptions(listOf(option.id))
        if (option.kind == RobotOption.Kind.Volume) {
            connection.robotOptionStates[option.id]?.get("value")?.doubleValue?.let { volume.value = it.toFloat() }
        }
    }

    KyklopScreen(
        title = stringResource(R.string.common_option),
        onBack = onBack,
    ) { padding ->
        Column(Modifier.padding(padding)) {
            if (option.id == "DoNotDisturbCapability") {
                DoNotDisturbSections(connection, option.explanation?.let { stringResource(it) })
                return@Column
            }
            if (option.id == "VoicePackManagementCapability") {
                UnsupportedRobotOptionCard(connection.configuration.address)
                return@Column
            }
            when (val kind = option.kind) {
                RobotOption.Kind.Volume -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(option.title(resources), style = MaterialTheme.typography.titleMedium)
                    Slider(
                        state = volume,
                        onValueChange = { volume.value = it },
                        enabled = !isExecuting,
                        onValueChangeFinished = {
                            scope.launch {
                                isExecuting = true
                                connection.setSpeakerVolume(volume.value.roundToInt())
                                isExecuting = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = option.title(resources) },
                    )
                    Text(formatPercent(volume.value / 100.0), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is RobotOption.Kind.Trigger -> Button(
                    onClick = { scope.launch { option.runTrigger(kind.action, connection) } },
                    modifier = Modifier.padding(16.dp),
                ) { Text(stringResource(R.string.common_run)) }
                else -> RobotOptionRow(connection, option, onOpenDetail = {}, onLongClick = null, showsFavoriteBadge = false)
            }
        }
    }
}
