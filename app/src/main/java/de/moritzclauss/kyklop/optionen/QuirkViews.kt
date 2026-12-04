// The robot's directly operable quirks.
// iOS counterpart: Optionen/QuirkViews.swift.

package de.moritzclauss.kyklop.optionen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.stringResource
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.CompactActionButton
import de.moritzclauss.kyklop.main.EmptyState
import de.moritzclauss.kyklop.main.FavoriteActions
import de.moritzclauss.kyklop.main.KyklopScreen
import de.moritzclauss.kyklop.main.MenuOptionRow
import de.moritzclauss.kyklop.main.OptionRow
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.RobotDefaultsKey
import de.moritzclauss.kyklop.main.RobotQuirk
import de.moritzclauss.kyklop.main.SectionFooter
import de.moritzclauss.kyklop.main.SectionHeader
import de.moritzclauss.kyklop.main.belongsToStation
import de.moritzclauss.kyklop.main.isTrigger
import de.moritzclauss.kyklop.main.quirkImage
import de.moritzclauss.kyklop.main.rememberStoredIDSet
import de.moritzclauss.kyklop.main.toggleValues
import de.moritzclauss.kyklop.main.toggled
import de.moritzclauss.kyklop.main.triggerValue
import de.moritzclauss.kyklop.reinigung.RefreshableList
import kotlinx.coroutines.launch

/** All quirks, grouped into robot and dock. */
@Composable
fun AllQuirksView(connection: RobotConnection, onBack: () -> Unit) {
    val robotQuirks = connection.quirks.filterNot { it.belongsToStation }
    val stationQuirks = connection.quirks.filter { it.belongsToStation }
    LaunchedEffect(connection) { connection.refreshQuirks() }

    KyklopScreen(title = stringResource(R.string.quirks_title), onBack = onBack) { padding ->
        if (connection.isLoadingQuirks && connection.quirks.isEmpty()) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@KyklopScreen
        }
        if (connection.quirks.isEmpty()) {
            EmptyState(stringResource(R.string.quirks_empty_title), R.drawable.ic_toggle_on, Modifier.padding(padding))
            return@KyklopScreen
        }
        RefreshableList(onRefresh = connection::refreshQuirks, modifier = Modifier.padding(padding)) {
            if (robotQuirks.isNotEmpty()) quirkSection(R.string.quirks_robot_section, robotQuirks, connection)
            if (stationQuirks.isNotEmpty()) quirkSection(R.string.quirks_dock_section, stationQuirks, connection)
        }
    }
}

/** List section with a header and one row per quirk. */
private fun LazyListScope.quirkSection(title: Int, quirks: List<RobotQuirk>, connection: RobotConnection) {
    item { SectionHeader(stringResource(title)) }
    items(quirks, key = { it.id }) { quirk ->
        val favorites = rememberStoredIDSet(RobotDefaultsKey.FavoriteQuirks)
        val isFavorite = quirk.id in favorites.value
        FavoriteActions(isFavorite, onToggle = { favorites.value = favorites.value.toggled(quirk.id) }) { onLongClick ->
            QuirkRow(connection, quirk, onLongClick, showsFavoriteBadge = isFavorite)
        }
    }
    item { SectionFooter(stringResource(R.string.robot_options_favoriteHint_android)) }
}

/** A single quirk: trigger, switch or picker, depending on the values Valetudo offers. */
@Composable
fun QuirkRow(connection: RobotConnection, quirk: RobotQuirk, onLongClick: (() -> Unit)?, showsFavoriteBadge: Boolean) {
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var isExecuting by remember { mutableStateOf(false) }
    val title = ValetudoQuirkText.title(resources, quirk.id, quirk.title)
    val description = quirk.description.takeIf { it.isNotEmpty() }?.let { ValetudoQuirkText.description(resources, quirk.id, it) }

    /** Returns whether Valetudo accepted the value. */
    suspend fun execute(value: String): Boolean {
        isExecuting = true
        connection.setQuirk(quirk, value)
        isExecuting = false
        return connection.commandErrorMessage == null
    }

    val toggleValues = quirk.toggleValues
    when {
        quirk.isTrigger -> OptionRow(
            title = title,
            subtitle = description,
            icon = quirkImage(quirk),
            onLongClick = onLongClick,
            showsFavoriteBadge = showsFavoriteBadge,
            trailing = { CompactActionButton(R.drawable.ic_play_arrow_fill1, title) { execute(quirk.triggerValue) } },
        )
        toggleValues != null -> {
            val isOn = quirk.value == toggleValues.first
            OptionRow(
                title = title,
                subtitle = description,
                icon = quirkImage(quirk),
                onClick = { scope.launch { execute(if (isOn) toggleValues.second else toggleValues.first) } },
                onLongClick = onLongClick,
                enabled = !isExecuting,
                showsFavoriteBadge = showsFavoriteBadge,
                trailing = { Switch(checked = isOn, onCheckedChange = null, enabled = !isExecuting) },
            )
        }
        else -> {
            val current = quirk.value.takeIf { it in quirk.options } ?: quirk.options.firstOrNull()
            MenuOptionRow(
                title = title,
                subtitle = description,
                icon = quirkImage(quirk),
                valueText = current?.let { ValetudoQuirkText.option(resources, it) } ?: "",
                options = quirk.options.map { ValetudoQuirkText.option(resources, it) to it },
                selection = current,
                onSelect = { value -> if (value != null && value != quirk.value) scope.launch { execute(value) } },
                enabled = !isExecuting,
                onLongClick = onLongClick,
                showsFavoriteBadge = showsFavoriteBadge,
            )
        }
    }
}
