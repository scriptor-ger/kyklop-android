// Shared UI building blocks and display logic. Parts that are only needed together with the map, routines or
// options (room symbols, quirks, weekdays, favorites) are also collected here.
// iOS counterpart: Main/UIUtilities.swift.

package de.moritzclauss.kyklop.main

import android.content.res.Resources
import androidx.annotation.DrawableRes
import de.moritzclauss.kyklop.ui.theme.LocalStatusColors
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.moritzclauss.kyklop.R
import kotlin.math.floor
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** From this font scale on, a text size counts as an accessibility size (iOS: isAccessibilitySize). */
private const val ACCESSIBILITY_FONT_SCALE = 1.5f

/** Whether the current font scale counts as an accessibility size. */
@Composable
fun isAccessibilityFontScale(): Boolean = LocalDensity.current.fontScale >= ACCESSIBILITY_FONT_SCALE

/**
 * Shared screen frame: top app bar with title, optional back arrow and actions. Replaces the navigation title
 * and toolbar of the iOS screens.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KyklopScreen(
    title: String,
    onBack: (() -> Unit)? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.common_back_android))
                        }
                    } else {
                        navigationIcon()
                    }
                },
                actions = { actions() },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = floatingActionButton,
        content = content,
    )
}

/** Header of a list group (iOS: section header). */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

/** Explanatory text below a list group (iOS: section footer). */
@Composable
fun SectionFooter(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/**
 * Shared list row with icon, title, optional description and trailing content such as a switch, picker,
 * button or value. At accessibility text sizes the trailing content moves below the text so neither title nor
 * control is cut off.
 */
@Composable
fun OptionRow(
    title: String,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    tint: Color? = null,
    onClick: (() -> Unit)? = null,
    /** Long press, e.g. for the favorites menu. */
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    /** Marks favorites with a star after the title (iOS: FavoriteBadge on the icon tile). */
    showsFavoriteBadge: Boolean = false,
    /**
     * Opens a separate screen; shows a chevron on the right (iOS: disclosure indicator of NavigationLink).
     */
    navigates: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val stacked = isAccessibilityFontScale()
    val favoriteText = stringResource(R.string.options_favorite_badge)
    ListItem(
        modifier = when {
            onClick != null || onLongClick != null ->
                modifier.combinedClickable(enabled = enabled, onClick = onClick ?: {}, onLongClick = onLongClick)
            else -> modifier
        },
        leadingContent = {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        supportingContent = if (subtitle.isNullOrEmpty() && !(stacked && trailing != null)) {
            null
        } else {
            {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!subtitle.isNullOrEmpty()) Text(subtitle)
                    if (stacked) trailing?.invoke()
                }
            }
        },
        // ListItem uses a small label style for trailing content; values should use body text size, as in
        // iOS.
        trailingContent = when {
            stacked || trailing == null -> if (navigates) ({ NavigationChevron() }) else null
            else -> {
                {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ProvideTextStyle(MaterialTheme.typography.bodyLarge) { trailing() }
                        if (navigates) NavigationChevron()
                    }
                }
            }
        },
        colors = ListItemDefaults.colors(),
    ) {
        // Favorites carry a star right after the title, as usual in Android lists. The iOS approach (star on
        // the icon with a cut-out corner) needs icon tiles, which Android does not have.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, modifier = Modifier.weight(1f, fill = false))
            if (showsFavoriteBadge) {
                Icon(
                    painterResource(R.drawable.ic_star_fill1),
                    contentDescription = favoriteText,
                    tint = LocalStatusColors.current.warning,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** Round delete button: a red circle with a white trash can, e.g. for zones, targets and map objects. */
@Composable
fun DeleteIconButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilledIconButton(
        onClick = onClick,
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
        ),
        modifier = modifier,
    ) {
        Icon(painterResource(R.drawable.ic_delete), contentDescription = stringResource(R.string.common_delete))
    }
}

/** Chevron at the end of rows that open a separate screen. */
@Composable
fun NavigationChevron() {
    Icon(
        painterResource(R.drawable.ic_chevron_right),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * Uniform display of a missing robot connection. [fullScreen] shows an empty state across the whole area,
 * otherwise compact rows within a list. Without [retry], no action appears.
 */
@Composable
fun ConnectionUnavailableView(
    message: UiText,
    modifier: Modifier = Modifier,
    fullScreen: Boolean = true,
    retry: (suspend () -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    if (fullScreen) {
        EmptyState(
            title = stringResource(R.string.connection_disconnected),
            icon = R.drawable.ic_wifi_off,
            message = message.asString(),
            modifier = modifier,
            // Intentionally at the top instead of centered, so the message sits right below the title.
            alignment = Alignment.TopCenter,
        ) {
            if (retry != null) {
                TextButton(onClick = { scope.launch { retry() } }) { Text(stringResource(R.string.common_retry)) }
            }
        }
    } else {
        Column(modifier) {
            OptionRow(
                title = stringResource(R.string.connection_disconnected),
                subtitle = message.asString(),
                icon = R.drawable.ic_wifi_off,
            )
            if (retry != null) {
                TextButton(onClick = { scope.launch { retry() } }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(stringResource(R.string.common_retry))
                }
            }
        }
    }
}

/** Empty state with icon, title and optional text (iOS: ContentUnavailableView). */
@Composable
fun EmptyState(
    title: String,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    message: String? = null,
    alignment: Alignment = Alignment.Center,
    actions: @Composable ColumnScope.() -> Unit = {},
) {
    androidx.compose.foundation.layout.Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = alignment) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.widthIn(max = 480.dp).padding(top = 32.dp),
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            if (message != null) {
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            actions()
        }
    }
}

/** Central error dialog. [onDismiss] clears the message. */
@Composable
fun ErrorAlert(title: String, message: UiText?, onDismiss: () -> Unit) {
    if (message == null) return
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_ok)) } },
        title = { Text(title) },
        text = { Text(message.asString()) },
    )
}

/** Dialog for failed robot commands. */
@Composable
fun CommandErrorAlert(connection: RobotConnection) {
    ErrorAlert(
        title = stringResource(R.string.error_commandFailed_title),
        message = connection.commandErrorMessage,
        onDismiss = connection::dismissCommandError,
    )
}

/**
 * Action button that shows the progress of a command itself: a progress indicator during the request, then
 * briefly a check mark with haptic feedback. Valetudo reports no state for triggers, so the successful
 * response serves as confirmation. The action returns `true` if the command was accepted.
 */
@Composable
fun CompactActionButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    enabled: Boolean = true,
    action: suspend () -> Boolean,
) {
    var phase by remember { mutableStateOf(ActionPhase.Idle) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    FilledIconButton(
        onClick = {
            if (phase != ActionPhase.Idle) return@FilledIconButton
            scope.launch {
                phase = ActionPhase.Running
                if (action()) {
                    phase = ActionPhase.Succeeded
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    delay(1.5.seconds)
                }
                phase = ActionPhase.Idle
            }
        },
        enabled = enabled && phase == ActionPhase.Idle,
        modifier = Modifier.semantics { this.contentDescription = contentDescription },
    ) {
        when (phase) {
            ActionPhase.Idle -> Icon(painterResource(icon), contentDescription = null)
            ActionPhase.Running -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            ActionPhase.Succeeded -> Icon(painterResource(R.drawable.ic_check), contentDescription = null)
        }
    }
}

/** Phases of a [CompactActionButton]: idle, request running, briefly confirmed. */
private enum class ActionPhase { Idle, Running, Succeeded }

/** Row with a title and a value (iOS: LabeledContent). */
@Composable
fun LabeledContent(label: String, value: String) {
    ListItem(
        trailingContent = { Text(value, style = MaterialTheme.typography.bodyLarge) },
    ) { Text(label) }
}

/** Readable content width on tablets so lists do not span the full width. */
fun Modifier.readableWidth(): Modifier = this.widthIn(max = 720.dp).fillMaxWidth()

/** Remaining life from 0 to 1; `null` if Valetudo reports no maximum. */
val RobotConsumable.percentage: Double?
    get() {
        val maxValue = maxValue ?: return null
        if (maxValue <= 0) return null
        return (remaining.value / maxValue).coerceIn(0.0, 1.0)
    }

/** Localized consumable name. */
fun consumableTitle(resources: Resources, item: RobotConsumable): String =
    ValetudoDisplayText.consumableTitle(resources, item.type, item.subType)

/** Symbol for a consumable, guessed from its type and subtype. */
@DrawableRes
fun consumableImage(consumable: RobotConsumable): Int {
    val value = "${consumable.type} ${consumable.subType ?: ""}".lowercase()
    return when {
        value.contains("sensor") -> R.drawable.ic_sensors
        value.contains("filter") -> R.drawable.ic_air
        listOf("mop", "water", "tank", "detergent").any(value::contains) -> R.drawable.ic_water_drop_fill1
        else -> R.drawable.ic_cleaning_services_fill1
    }
}

/** As in iOS, the icon determines the category of the preset. */
fun presetDisplayText(resources: Resources, value: String, @DrawableRes icon: Int): String {
    val category = when (icon) {
        R.drawable.ic_tune -> ValetudoValueCategory.OperationMode
        R.drawable.ic_mode_fan_fill1 -> ValetudoValueCategory.FanSpeed
        else -> ValetudoValueCategory.WaterGrade
    }
    return ValetudoDisplayText.text(resources, value, category)
}

/** Title for a Valetudo dock status. */
fun stationStatusTitle(resources: Resources, status: String): String = when (status.lowercase()) {
    "cleaning" -> resources.getString(R.string.dock_status_cleaning)
    "drying" -> resources.getString(R.string.dock_status_drying)
    "emptying" -> resources.getString(R.string.home_status_emptying)
    "pause" -> resources.getString(R.string.dock_status_paused)
    "error" -> resources.getString(R.string.dock_status_error)
    "idle" -> resources.getString(R.string.dock_status_idle)
    else -> ValetudoDisplayText.text(resources, status, ValetudoValueCategory.DockStatus)
}

/** Symbol for a Valetudo dock status. */
@DrawableRes
fun stationStatusImage(status: String): Int = when (status.lowercase()) {
    "cleaning" -> R.drawable.ic_water_drop_fill1
    "drying" -> R.drawable.ic_heat
    "emptying" -> R.drawable.ic_delete_sweep
    "pause" -> R.drawable.ic_pause_circle_fill1
    "error" -> R.drawable.ic_warning_fill1
    else -> R.drawable.ic_home_fill1
}

/**
 * Remaining consumable time as hours, or days and hours above 24 hours. Valetudo reports the value in the
 * given unit; unknown units are treated as hours.
 */
fun consumableDurationText(resources: Resources, value: Double, unit: String): String {
    val hours = when (unit.lowercase()) {
        "millisecond", "milliseconds" -> value / 3_600_000
        "second", "seconds" -> value / 3_600
        "minute", "minutes" -> value / 60
        "day", "days" -> value * 24
        else -> value
    }

    fun hourText(count: Int) =
        if (count == 1) resources.getString(R.string.duration_oneHour) else resources.getString(R.string.duration_hours, count)

    val wholeHours = maxOf(floor(hours).toInt(), 0)
    if (wholeHours <= 24) return hourText(wholeHours)

    val days = wholeHours / 24
    val dayText = if (days == 1) resources.getString(R.string.duration_oneDay) else resources.getString(R.string.duration_days, days)
    return "$dayText, ${hourText(wholeHours % 24)}"
}

/**
 * Set of IDs for the active robot, stored as "|"-separated text as in iOS (`StoredIDSet`). Favorites and read
 * state are shared by several screens; the format is defined only here. Since [AppDefaults] is observable,
 * all screens see changes immediately.
 */
class StoredIDSet(private val defaults: AppDefaults, key: RobotDefaultsKey) {
    private val storageKey = key.keyForActiveRobot(defaults)

    var value: Set<String>
        get() = defaults.string(storageKey)?.split("|")?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
        set(newValue) = defaults.setString(storageKey, newValue.sorted().joinToString("|"))

    fun insert(member: String) {
        value = value + member
    }
}

/** [StoredIDSet] for the active robot, remembered across recompositions. */
@Composable
fun rememberStoredIDSet(key: RobotDefaultsKey): StoredIDSet {
    val defaults = LocalAppDefaults.current
    return remember(defaults, key) { StoredIDSet(defaults, key) }
}

/** Removes the element if present, otherwise inserts it. */
fun <T> Set<T>.toggled(member: T): Set<T> = if (member in this) this - member else this + member

/** Row with a progress indicator and text, e.g. while searching. */
@Composable
fun ProgressRow(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Room symbols. The same identifiers as in iOS (SF Symbol names) are stored so rules and saved values stay
 * the same; the matching Material Symbol is displayed.
 */
object SegmentSymbol {
    /** Symbol for rooms without a matching rule. */
    const val FALLBACK_NAME = "square.split.bottomrightquarter.fill"

    /** SF Symbol names mapped to their Material Symbol drawables. */
    private val drawables = linkedMapOf(
        "sofa.fill" to R.drawable.ic_weekend_fill1,
        "cooktop.fill" to R.drawable.ic_cooking_fill1,
        "fork.knife" to R.drawable.ic_restaurant,
        "bed.double.fill" to R.drawable.ic_bed_fill1,
        "figure.child.circle.fill" to R.drawable.ic_child_care_fill1,
        "bathtub.fill" to R.drawable.ic_bathtub_fill1,
        "shower.fill" to R.drawable.ic_shower_fill1,
        "toilet.fill" to R.drawable.ic_wc,
        "washer.fill" to R.drawable.ic_local_laundry_service_fill1,
        "lamp.desk.fill" to R.drawable.ic_desk_fill1,
        "gamecontroller.fill" to R.drawable.ic_sports_esports_fill1,
        "person.circle.fill" to R.drawable.ic_account_circle_fill1,
        "tv.fill" to R.drawable.ic_tv_fill1,
        "books.vertical.fill" to R.drawable.ic_menu_book_fill1,
        "dumbbell.fill" to R.drawable.ic_fitness_center,
        "tshirt.fill" to R.drawable.ic_checkroom,
        "stairs" to R.drawable.ic_stairs_fill1,
        "car.fill" to R.drawable.ic_directions_car_fill1,
        "door.garage.closed" to R.drawable.ic_garage_fill1,
        "pawprint.fill" to R.drawable.ic_pets,
        "leaf.fill" to R.drawable.ic_eco_fill1,
        "archivebox.fill" to R.drawable.ic_inventory_2_fill1,
        "cabinet.fill" to R.drawable.ic_shelves_fill1,
        "wrench.and.screwdriver.fill" to R.drawable.ic_handyman_fill1,
        FALLBACK_NAME to R.drawable.ic_grid_view_fill1,
    )

    /** Symbols that can be chosen manually for a room in editing mode. */
    val choices: List<String> = drawables.keys.toList()

    /** Drawable for a stored symbol name; unknown names fall back to a generic room symbol. */
    @DrawableRes
    fun drawable(name: String): Int = drawables[name] ?: R.drawable.ic_grid_view_fill1

    /** A manually chosen symbol takes precedence over the name rules. */
    fun systemName(segmentName: String?, custom: String?): String = custom ?: systemName(segmentName)

    /** Symbol for a room name according to the word fragment rules. */
    fun systemName(segmentName: String?): String {
        val name = java.text.Normalizer.normalize(segmentName ?: "", java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
        return rules.firstOrNull { (keyword, _) -> name.contains(keyword) }?.second ?: FALLBACK_NAME
    }

    /**
     * Word fragments for automatic symbol selection, German and English mixed. The first match wins, so
     * specific terms come before general ones: compound terms first, short fragments last. Fragments are
     * lowercase and without umlauts.
     */
    private val rules = listOf(
        // Compound terms
        "waschkuche" to "washer.fill",
        "guest toilet" to "toilet.fill",
        "guest wc" to "toilet.fill",
        "gaste-wc" to "toilet.fill",
        "gaste wc" to "toilet.fill",
        "gastewc" to "toilet.fill",
        "guest bath" to "bathtub.fill",
        "gastebad" to "bathtub.fill",
        "kinderbad" to "bathtub.fill",
        "kids bath" to "bathtub.fill",
        // General terms
        "toilet" to "toilet.fill",
        "arbeit" to "lamp.desk.fill",
        "office" to "lamp.desk.fill",
        "study" to "lamp.desk.fill",
        "buro" to "lamp.desk.fill",
        "gaming" to "gamecontroller.fill",
        "spiel" to "gamecontroller.fill",
        "game" to "gamecontroller.fill",
        "schlaf" to "bed.double.fill",
        "bett" to "bed.double.fill",
        "kitchen" to "cooktop.fill",
        "kuche" to "cooktop.fill",
        "koch" to "cooktop.fill",
        "nursery" to "figure.child.circle.fill",
        "child" to "figure.child.circle.fill",
        "kind" to "figure.child.circle.fill",
        "living" to "sofa.fill",
        "lounge" to "sofa.fill",
        "wohn" to "sofa.fill",
        "besuch" to "person.circle.fill",
        "guest" to "person.circle.fill",
        "gast" to "person.circle.fill",
        "laundry" to "washer.fill",
        "wasch" to "washer.fill",
        "bath" to "bathtub.fill",
        // Short fragments
        "bad" to "bathtub.fill",
        "bed" to "bed.double.fill",
        "kid" to "figure.child.circle.fill",
        "klo" to "toilet.fill",
        "wc" to "toilet.fill",
    )
}

/**
 * Row with a dropdown menu for a choice, e.g. mode or fan speed (iOS: menu-style Picker). [options] are pairs
 * of text and value; the selected entry has a check mark.
 */
@Composable
fun <T> MenuOptionRow(
    title: String,
    @DrawableRes icon: Int,
    valueText: String,
    options: List<Pair<String, T>>,
    selection: T,
    onSelect: (T) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    showsFavoriteBadge: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    OptionRow(
        title = title,
        icon = icon,
        subtitle = subtitle,
        onClick = { expanded = true },
        onLongClick = onLongClick,
        enabled = enabled,
        showsFavoriteBadge = showsFavoriteBadge,
        trailing = {
            // The menu is anchored to the value, not the whole row, so it opens right next to the element
            // that triggered it, as Material recommends for menus.
            Box {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(valueText, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null)
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    options.forEach { (label, value) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            trailingIcon = if (value == selection) ({ Icon(painterResource(R.drawable.ic_check), null) }) else null,
                            onClick = {
                                expanded = false
                                onSelect(value)
                            },
                        )
                    }
                }
            }
        },
    )
}

/**
 * Swipe left to delete, as in iOS without full-swipe automation: the row returns and [onDelete] asks for
 * confirmation in a dialog. TalkBack offers the same action as an accessibility action.
 */
@Composable
fun SwipeToDeleteBox(onDelete: () -> Unit, content: @Composable () -> Unit) {
    val dismissState = rememberSwipeToDismissBoxState()
    val deleteTitle = stringResource(R.string.common_delete)
    LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
            onDelete()
            dismissState.reset()
        }
    }
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        modifier = Modifier.semantics { customActions = listOf(CustomAccessibilityAction(deleteTitle) { onDelete(); true }) },
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(painterResource(R.drawable.ic_delete), contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) { content() }
}

/** Confirmation dialog for a destructive action. */
@Composable
fun DestructiveConfirmation(title: String, confirmTitle: String, onConfirm: () -> Unit, onDismiss: () -> Unit, message: String? = null) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = message?.let { { Text(it) } },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(confirmTitle) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** New routine with the default values from iOS. */
fun RobotTimer.Companion.new(): RobotTimer = RobotTimer(
    id = java.util.UUID.randomUUID().toString().uppercase(),
    label = null,
    enabled = false,
    dow = emptyList(),
    hour = 10,
    minute = 0,
    action = RobotTimerAction(
        type = "full_cleanup",
        params = RobotTimerActionParameters(segmentIds = emptyList(), iterations = 1, customOrder = false),
    ),
    preActions = emptyList(),
)

/**
 * Current offset of the device time zone from UTC in minutes, like `TimeZone.current.secondsFromGMT()` in
 * iOS.
 */
fun currentUTCOffsetMinutes(): Int = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000

/** Valetudo stores times in UTC; the app shows and edits them in local time. */
fun RobotTimer.convertedFromUTCToLocal(offsetMinutes: Int = currentUTCOffsetMinutes()) = shifted(offsetMinutes)

/** Converts a routine edited in local time back to UTC for Valetudo. */
fun RobotTimer.convertedFromLocalToUTC(offsetMinutes: Int = currentUTCOffsetMinutes()) = shifted(-offsetMinutes)

/** Shifts time and weekdays by the offset, moving weekdays when the time crosses midnight. */
private fun RobotTimer.shifted(offsetMinutes: Int): RobotTimer {
    val shiftedMinutes = hour * 60 + minute + offsetMinutes
    val dayOffset = Math.floorDiv(shiftedMinutes, 1_440)
    val normalizedMinutes = Math.floorMod(shiftedMinutes, 1_440)
    return copy(
        hour = normalizedMinutes / 60,
        minute = normalizedMinutes % 60,
        dow = dow.map { Math.floorMod(it + dayOffset, 7) },
    )
}

/**
 * Short summary of a routine's weekdays (0 = Sunday), in the locale's calendar order. Three or more
 * consecutive days are shown as a range, e.g. "Mon - Wed, Sat".
 */
fun weekdaySummary(days: List<Int>, locale: java.util.Locale = java.util.Locale.getDefault()): String {
    val selectedDays = days.map { it.coerceIn(0, 6) }.toSet()
    val runs = mutableListOf<List<Int>>()
    var currentRun = mutableListOf<Int>()
    for (day in orderedWeekdays(locale)) {
        if (day in selectedDays) {
            currentRun += day
        } else if (currentRun.isNotEmpty()) {
            runs += currentRun
            currentRun = mutableListOf()
        }
    }
    if (currentRun.isNotEmpty()) runs += currentRun
    return runs.joinToString(", ") { run ->
        if (run.size > 2) "${weekdayName(run.first(), locale)} - ${weekdayName(run.last(), locale)}" else run.joinToString(", ") { weekdayName(it, locale) }
    }
}

/** Weekdays (0 = Sunday) starting with the locale's first day of the week. */
fun orderedWeekdays(locale: java.util.Locale = java.util.Locale.getDefault()): List<Int> {
    val first = java.time.temporal.WeekFields.of(locale).firstDayOfWeek.value % 7
    return (0 until 7).map { (first + it) % 7 }
}

/** Name of a weekday (0 = Sunday), short like "Mon" or written out. */
fun weekdayName(day: Int, locale: java.util.Locale = java.util.Locale.getDefault(), full: Boolean = false): String {
    val dayOfWeek = java.time.DayOfWeek.of(if (day == 0) 7 else day)
    return dayOfWeek.getDisplayName(if (full) java.time.format.TextStyle.FULL else java.time.format.TextStyle.SHORT, locale)
}

/** Values for quirks that can be shown as a switch; `null` if there is no on/off pair. */
val RobotQuirk.toggleValues: Pair<String, String>?
    get() {
        if (id == "66adac0f-0a16-4049-b6ac-080ef702bb39") {
            val wet = options.firstOrNull { it.lowercase() == "wet" }
            val dry = options.firstOrNull { it.lowercase() == "dry" }
            if (wet != null && dry != null) return wet to dry
        }
        if (options.isEmpty()) return "true" to "false"
        val enabledAliases = setOf("true", "enabled", "enable", "on", "active", "activate")
        val disabledAliases = setOf("false", "disabled", "disable", "off", "inactive", "deactivate")
        if (options.size != 2) return null
        val enabled = options.firstOrNull { it.lowercase() in enabledAliases } ?: return null
        val disabled = options.firstOrNull { it.lowercase() in disabledAliases } ?: return null
        return enabled to disabled
    }

/** Valetudo marks one-off actions with the option `select_to_trigger`. */
val RobotQuirk.isTrigger: Boolean get() = "select_to_trigger" in options

/** Value that runs the trigger. */
val RobotQuirk.triggerValue: String
    get() = if (isTrigger) {
        options.firstOrNull { it != "select_to_trigger" } ?: "trigger"
    } else {
        options.firstOrNull() ?: if (value == "true") "false" else "true"
    }

/**
 * Whether the quirk concerns the dock, guessed from its texts; the Water Hookup Test is assigned explicitly.
 */
val RobotQuirk.belongsToStation: Boolean
    get() {
        if (id == "86094736-d66e-40c3-807c-3f5ef33cbf09") return true
        val searchableText = "$id $title $description".lowercase()
        return listOf("dock", "station", "auto empty", "auto-empty", "mop wash", "mop dry", "dustbin").any(searchableText::contains)
    }

/** Symbol for a quirk, guessed from keywords in its ID and title. */
@DrawableRes
fun quirkImage(quirk: RobotQuirk): Int {
    val value = (quirk.id + quirk.title).lowercase()
    return when {
        value.contains("volume") || value.contains("sound") -> R.drawable.ic_volume_up
        value.contains("led") || value.contains("light") -> R.drawable.ic_lightbulb
        value.contains("dock") -> R.drawable.ic_home_fill1
        value.contains("mop") -> R.drawable.ic_cleaning_services_fill1
        value.contains("carpet") -> R.drawable.ic_grid_on
        value.contains("fan") -> R.drawable.ic_mode_fan_fill1
        else -> R.drawable.ic_toggle_on
    }
}

/** Label of the favorite action, shared by menu, accessibility and bar. */
@Composable
fun favoriteActionTitle(isFavorite: Boolean): String =
    stringResource(if (isFavorite) R.string.quirks_favorite_remove else R.string.quirks_favorite_add)

/**
 * Adds or removes favorites by long press (dropdown menu) and as an accessibility action (iOS: context menu,
 * swipe and accessibility action). [content] receives the long-press action; the row marks favorites itself
 * with a star when [showsBadge] is set.
 */
@Composable
fun FavoriteActions(
    isFavorite: Boolean,
    onToggle: () -> Unit,
    content: @Composable (onLongClick: () -> Unit) -> Unit,
) {
    var showsMenu by remember { mutableStateOf(false) }
    val title = favoriteActionTitle(isFavorite)
    Box(Modifier.semantics { customActions = listOf(CustomAccessibilityAction(title) { onToggle(); true }) }) {
        content { showsMenu = true }
        DropdownMenu(expanded = showsMenu, onDismissRequest = { showsMenu = false }) {
            DropdownMenuItem(
                text = { Text(title) },
                leadingIcon = { Icon(painterResource(if (isFavorite) R.drawable.ic_star else R.drawable.ic_star_fill1), null) },
                onClick = {
                    showsMenu = false
                    onToggle()
                },
            )
        }
    }
}

/**
 * Enumeration with "or", e.g. "rename, split or hide" (iOS: `.list(type: .or)`). From Android 13 on, ICU
 * formats it according to the locale; before that, a simple "a, b or c".
 */
fun orList(resources: Resources, items: List<String>): String {
    if (items.size <= 1) return items.firstOrNull() ?: ""
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        return android.icu.text.ListFormatter.getInstance(
            java.util.Locale.getDefault(),
            android.icu.text.ListFormatter.Type.OR,
            android.icu.text.ListFormatter.Width.WIDE,
        ).format(items)
    }
    return items.dropLast(1).joinToString(", ") + " " + resources.getString(R.string.list_or_android) + " " + items.last()
}

/** Enumeration with "and" according to the locale, e.g. "a, b and c" (iOS: `.list(type: .and)`). */
fun andList(items: List<String>): String = android.icu.text.ListFormatter.getInstance().format(items)

/** Material time picker in a dialog; 12- or 24-hour format according to the system setting. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeSelectionDialog(title: String, hour: Int, minute: Int, onConfirm: (Int, Int) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state = rememberTimePickerState(hour, minute, android.text.format.DateFormat.is24HourFormat(context))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimePicker(state) },
        confirmButton = { TextButton(onClick = { onConfirm(state.hour, state.minute) }) { Text(stringResource(R.string.common_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
