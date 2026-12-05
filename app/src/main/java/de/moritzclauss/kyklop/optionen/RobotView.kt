// Root page of the Options tab with favorites and the further options.
// iOS counterpart: Optionen/RobotView.swift.

package de.moritzclauss.kyklop.optionen

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import de.moritzclauss.kyklop.BuildConfig
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.KyklopNavDisplay
import de.moritzclauss.kyklop.main.ConnectionUnavailableView
import de.moritzclauss.kyklop.main.FavoriteActions
import de.moritzclauss.kyklop.main.KyklopScreen
import de.moritzclauss.kyklop.main.OptionRow
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.RobotDefaultsKey
import de.moritzclauss.kyklop.main.RobotSwitcherMenu
import de.moritzclauss.kyklop.main.SectionHeader
import de.moritzclauss.kyklop.main.rememberStoredIDSet
import de.moritzclauss.kyklop.reinigung.RefreshableList
import java.text.Collator
import kotlinx.serialization.Serializable

/** Destinations in the Options tab. */
@Serializable
sealed interface OptionsRoute : NavKey {
    @Serializable data object Root : OptionsRoute
    @Serializable data class Category(val category: RobotOptionCategory) : OptionsRoute
    @Serializable data class OptionDetail(val id: String) : OptionsRoute
    @Serializable data object Quirks : OptionsRoute
    @Serializable data object Map : OptionsRoute
    @Serializable data object About : OptionsRoute
    @Serializable data object ConnectionEdit : OptionsRoute
    @Serializable data object Privacy : OptionsRoute
    @Serializable data object LegalNotice : OptionsRoute
    @Serializable data object Licenses : OptionsRoute
    @Serializable data class LicenseText(val license: ThirdPartyLicense) : OptionsRoute

    // A sheet in iOS; a separate screen on Android.
    @Serializable data object Update : OptionsRoute
    @Serializable data object Changelog : OptionsRoute
}

/** Root page of the Options tab and its navigation stack. */
@Composable
fun RobotView(connection: RobotConnection, removeRobot: () -> Unit) {
    val backStack = rememberNavBackStack(OptionsRoute.Root)
    val back: () -> Unit = { if (backStack.size > 1) backStack.removeLastOrNull() }
    val navigate: (OptionsRoute) -> Unit = { backStack.add(it) }
    KyklopNavDisplay(
        backStack = backStack,
        onBack = back,
        entryProvider = entryProvider {
            entry<OptionsRoute.Root> { OptionsHome(connection, navigate) }
            entry<OptionsRoute.Category> {
                RobotOptionsView(connection, it.category, onOpenDetail = { option -> navigate(OptionsRoute.OptionDetail(option.id)) }, onBack = back)
            }
            entry<OptionsRoute.OptionDetail> { route ->
                val option = RobotOptions.available(connection).firstOrNull { it.id == route.id }
                if (option != null) RobotOptionDetailView(connection, option, back)
            }
            entry<OptionsRoute.Quirks> { AllQuirksView(connection, back) }
            entry<OptionsRoute.Privacy> { PrivacyPolicyView(back) }
            entry<OptionsRoute.LegalNotice> { LegalNoticeView(back) }
            entry<OptionsRoute.Licenses> { LicensesView(onOpenLicense = { navigate(OptionsRoute.LicenseText(it)) }, onBack = back) }
            entry<OptionsRoute.LicenseText> { LicenseTextView(it.license, back) }
            entry<OptionsRoute.Map> { RobotMapView(connection, back) }
            entry<OptionsRoute.About> {
                RobotAboutView(connection, removeRobot, onEditConnection = { navigate(OptionsRoute.ConnectionEdit) }, onBack = back)
            }
            entry<OptionsRoute.ConnectionEdit> { RobotConnectionEditView(connection, back) }
            entry<OptionsRoute.Update> { ValetudoUpdateView(connection, onOpenChangelog = { navigate(OptionsRoute.Changelog) }, onBack = back) }
            entry<OptionsRoute.Changelog> { ValetudoChangelogView(connection.nextValetudoChangelog.orEmpty(), back) }
        },
    )
}

/**
 * Content of the root page: favorites, option categories, quirks, map, robot info and the app's legal pages.
 */
@Composable
private fun OptionsHome(connection: RobotConnection, navigate: (OptionsRoute) -> Unit) {
    val resources = LocalResources.current
    val favoriteQuirkIDs = rememberStoredIDSet(RobotDefaultsKey.FavoriteQuirks)
    val favoriteOptionIDs = rememberStoredIDSet(RobotDefaultsKey.FavoriteRobotOptions)
    val isConnected = connection.errorMessage == null
    val collator = Collator.getInstance()

    val favoriteQuirks = connection.quirks.filter { it.id in favoriteQuirkIDs.value }
    val favoriteOptions = RobotOptions.available(connection)
        .filter { it.id in favoriteOptionIDs.value }
        .sortedWith { first, second -> collator.compare(first.title(resources), second.title(resources)) }
    val categories = RobotOptionCategory.entries.filter { category ->
        (category == RobotOptionCategory.General && RobotOption.LOCATE.id in connection.controls.capabilities) ||
            connection.controls.capabilities.any {
            it in RobotOptions.optionCapabilities && RobotOptions.category(it) == category
        }
    }

    LaunchedEffect(connection) {
        connection.refreshQuirks()
        connection.refreshRobotOptions(favoriteOptions.filter { it.valueField != null }.map { it.id })
    }

    KyklopScreen(
        title = stringResource(R.string.robot_title),
        actions = {
            if (isConnected) {
                val updateTitle = stringResource(
                    if (connection.isValetudoUpdateAvailable) R.string.updater_available else R.string.updater_title,
                )
                IconButton(onClick = { navigate(OptionsRoute.Update) }) {
                    BadgedBox(badge = { if (connection.isValetudoUpdateAvailable) Badge() }) {
                        Icon(painterResource(R.drawable.ic_download), contentDescription = updateTitle)
                    }
                }
            }
            RobotSwitcherMenu(connection)
        },
    ) { padding ->
        RefreshableList(
            onRefresh = {
                connection.refresh()
                connection.refreshQuirks()
            },
            modifier = Modifier.padding(padding),
        ) {
            if (isConnected && (favoriteQuirks.isNotEmpty() || favoriteOptions.isNotEmpty())) {
                item { SectionHeader(stringResource(R.string.robot_favorites_section)) }
                favoriteOptions.forEach { option ->
                    item(key = "option-${option.id}") {
                        FavoriteActions(true, onToggle = { favoriteOptionIDs.value = favoriteOptionIDs.value - option.id }) { onLongClick ->
                            RobotOptionRow(connection, option, { navigate(OptionsRoute.OptionDetail(it.id)) }, onLongClick, showsFavoriteBadge = false)
                        }
                    }
                }
                favoriteQuirks.forEach { quirk ->
                    item(key = "quirk-${quirk.id}") {
                        FavoriteActions(true, onToggle = { favoriteQuirkIDs.value = favoriteQuirkIDs.value - quirk.id }) { onLongClick ->
                            QuirkRow(connection, quirk, onLongClick, showsFavoriteBadge = false)
                        }
                    }
                }
            }
            if (isConnected) {
                item { SectionHeader(stringResource(R.string.robot_allOptions_section)) }
                categories.forEach { category ->
                    item(key = category.name) {
                        OptionRow(stringResource(category.title), category.icon, onClick = { navigate(OptionsRoute.Category(category)) }, navigates = true)
                    }
                }
                if ("QuirksCapability" in connection.controls.capabilities) {
                    item {
                        OptionRow(stringResource(R.string.robot_quirks_openAll), R.drawable.ic_toggle_on, onClick = { navigate(OptionsRoute.Quirks) }, navigates = true)
                    }
                }
                item {
                    OptionRow(stringResource(R.string.robot_options_map), R.drawable.ic_map_fill1, onClick = { navigate(OptionsRoute.Map) }, navigates = true)
                }
            }
            item {
                OptionRow(stringResource(R.string.robotInfo_about), R.drawable.ic_info, onClick = { navigate(OptionsRoute.About) }, navigates = true)
            }
            // Legal information stays reachable without a connection.
            item { SectionHeader(stringResource(R.string.robot_kyklop_section)) }
            item {
                OptionRow(stringResource(R.string.legal_privacy_title), R.drawable.ic_back_hand_fill1, onClick = { navigate(OptionsRoute.Privacy) }, navigates = true)
            }
            item {
                // The official app shows the legal notice on the website, forks show it in the app (see
                // build.gradle.kts).
                val legalNoticeURL = BuildConfig.LEGAL_NOTICE_URL
                if (legalNoticeURL != null) {
                    val uriHandler = LocalUriHandler.current
                    OptionRow(
                        stringResource(R.string.legal_notice_title),
                        R.drawable.ic_description_fill1,
                        onClick = { uriHandler.openUri(legalNoticeURL) },
                        trailing = { Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null) },
                    )
                } else {
                    OptionRow(stringResource(R.string.legal_notice_title), R.drawable.ic_description_fill1, onClick = { navigate(OptionsRoute.LegalNotice) }, navigates = true)
                }
            }
            item {
                OptionRow(stringResource(R.string.legal_licenses_title), R.drawable.ic_verified_fill1, onClick = { navigate(OptionsRoute.Licenses) }, navigates = true)
            }
            // Without a connection, the links above stay usable so "Remove Robot" and the legal information
            // remain reachable. The message follows them in the same list instead of covering them.
            connection.errorMessage?.let { message ->
                item { ConnectionUnavailableView(message, fullScreen = false) { connection.refresh() } }
            }
        }
    }
}
