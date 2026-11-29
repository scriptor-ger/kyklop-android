// Root view: switches between onboarding, robot setup and the main interface.
// iOS counterpart: Main/ContentView.swift.

package de.moritzclauss.kyklop.main

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/** Counterpart of `.environment(store)` in iOS. */
val LocalRobotStore = staticCompositionLocalOf<RobotStore> { error("RobotStore is missing") }
/** App-wide settings, provided at the root of the composition. */
val LocalAppDefaults = staticCompositionLocalOf<AppDefaults> { error("AppDefaults fehlen") }

/** Shows the main interface for the selected robot, or onboarding/setup while no robot exists. */
@Composable
fun ContentView(store: RobotStore, defaults: AppDefaults) {
    // Kept here so the selected tab survives when the main interface is rebuilt.
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.Cleaning) }

    CompositionLocalProvider(LocalRobotStore provides store, LocalAppDefaults provides defaults) {
        val robot = store.selectedRobot
        when {
            robot != null && store.isAddingRobot -> {
                // A sheet in iOS; on Android a separate full-screen page with a close action.
                BackHandler { store.isAddingRobot = false }
                SetupView(cancel = { store.isAddingRobot = false }) { newRobot ->
                    store.addRobot(newRobot)
                    store.isAddingRobot = false
                }
            }
            robot != null -> {
                // Switching robots or changing connection settings rebuilds the interface: a new connection
                // and every tab back on its root page, while the selected tab is kept.
                key("${robot.id}-${store.configurationRevision}") {
                    MainTabView(
                        robotID = robot.id,
                        configuration = store.configuration(robot),
                        selectedTab = selectedTab,
                        onSelectTab = { selectedTab = it },
                        removeRobot = { store.removeRobot(robot.id) },
                    )
                }
            }
            store.hasCompletedOnboarding -> SetupView { store.addRobot(it) }
            else -> OnboardingView { store.addRobot(it) }
        }
    }
}
