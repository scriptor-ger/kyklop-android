// Main navigation of the app. NavigationSuiteScaffold chooses a navigation bar (phone) or navigation rail
// (tablet, foldable) depending on the window size.
// iOS counterpart: Main/MainTabView.swift.

package de.moritzclauss.kyklop.main

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.reinigung.HomeView
import de.moritzclauss.kyklop.routinen.TimerListView
import de.moritzclauss.kyklop.optionen.RobotView
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** The top-level tabs of the main interface. */
enum class MainTab(
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    @DrawableRes val selectedIcon: Int,
) {
    Cleaning(R.string.tabs_cleaning, R.drawable.ic_auto_awesome, R.drawable.ic_auto_awesome_fill1),
    Routines(R.string.tabs_routines, R.drawable.ic_calendar_month, R.drawable.ic_calendar_month_fill1),
    Options(R.string.tabs_robot, R.drawable.ic_settings, R.drawable.ic_settings_fill1),
}

/** Keeps the connection alive across configuration changes (e.g. rotation). */
class RobotConnectionViewModel(robotID: UUID, configuration: RobotConfiguration, defaults: AppDefaults) : ViewModel() {
    val connection = RobotConnection(robotID, configuration, defaults, viewModelScope)
}

/** Owns the robot connection for the given configuration and shows the main navigation. */
@Composable
fun MainTabView(
    robotID: UUID,
    configuration: RobotConfiguration,
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    removeRobot: () -> Unit,
) {
    val defaults = LocalAppDefaults.current
    val viewModel = viewModel(key = "$robotID-${configuration.hashCode()}") {
        RobotConnectionViewModel(robotID, configuration, defaults)
    }
    MainTabContent(viewModel.connection, selectedTab, onSelectTab, removeRobot)
}

/** Main navigation for an existing connection; also used by previews. */
@Composable
internal fun MainTabContent(
    connection: RobotConnection,
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    removeRobot: () -> Unit = {},
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val isPreview = LocalInspectionMode.current

    // Refreshes on opening and whenever the app returns to the foreground; while the robot or the dock is
    // working, polls the status every 5 seconds.
    LaunchedEffect(connection, lifecycleOwner) {
        if (isPreview) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            connection.refresh()
            while (true) {
                delay(5.seconds)
                if (connection.needsStatusPolling) connection.refreshStatus()
            }
        }
    }

    NavigationSuiteScaffold(
        navigationSuiteItems = {
            MainTab.entries.forEach { tab ->
                val selected = tab == selectedTab
                item(
                    selected = selected,
                    onClick = { onSelectTab(tab) },
                    icon = { Icon(painterResource(if (selected) tab.selectedIcon else tab.icon), contentDescription = null) },
                    label = { Text(stringResource(tab.label)) },
                )
            }
        },
    ) {
        when (selectedTab) {
            MainTab.Cleaning -> HomeView(connection)
            MainTab.Routines -> TimerListView(connection)
            MainTab.Options -> RobotView(connection, removeRobot)
        }
    }
    CommandErrorAlert(connection)
}
