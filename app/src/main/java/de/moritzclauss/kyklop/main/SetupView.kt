// Setup of a Valetudo robot: automatic discovery on the local network and manual entry.
// iOS counterpart: Main/SetupView.swift.

package de.moritzclauss.kyklop.main

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.ui.theme.LocalStatusColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Root of the setup navigation: the list of discovered robots. */
@Serializable
internal data object SetupListRoute : NavKey

/** Navigation destinations within setup. */
@Serializable
sealed interface RobotSetupDestination : NavKey {
    @Serializable
    data object Manual : RobotSetupDestination

    @Serializable
    data class Discovered(val robot: DiscoveredRobot) : RobotSetupDestination
}

/**
 * Robot setup as a separate screen: shown after onboarding when no robot exists, otherwise for adding further
 * robots.
 */
@Composable
fun SetupView(
    /** Only set when adding further robots; without any robot, setup cannot be cancelled. */
    cancel: (() -> Unit)? = null,
    completeSetup: (NewRobot) -> Unit,
) {
    val discovery = rememberRobotDiscovery()
    val isPreview = LocalInspectionMode.current
    DisposableEffect(discovery) {
        // Previews have no network services.
        if (!isPreview) discovery.start()
        onDispose { discovery.stop() }
    }
    val backStack = rememberNavBackStack(SetupListRoute)
    KyklopNavDisplay(
        backStack = backStack,
        onBack = { if (backStack.size > 1) backStack.removeLastOrNull() },
        entryProvider = entryProvider {
            entry<SetupListRoute> {
                RobotSetupList(
                    discovery = discovery,
                    navigate = { backStack.add(it) },
                    onClose = cancel,
                    finish = cancel,
                )
            }
            robotSetupEntries(completeSetup) { backStack.removeLastOrNull() }
        },
    )
}

/** Setup destinations, shared by [SetupView] and onboarding. */
fun androidx.navigation3.runtime.EntryProviderScope<NavKey>.robotSetupEntries(
    completeSetup: (NewRobot) -> Unit,
    onBack: () -> Unit,
) {
    entry<RobotSetupDestination.Manual> {
        RobotConnectionForm(discoveredRobot = null, completeSetup = completeSetup, onBack = onBack)
    }
    entry<RobotSetupDestination.Discovered> { destination ->
        RobotConnectionForm(discoveredRobot = destination.robot, completeSetup = completeSetup, onBack = onBack)
    }
}

/** Creates a robot discovery that lives as long as the composition; the caller starts and stops it. */
@Composable
fun rememberRobotDiscovery(): RobotDiscovery {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember { RobotDiscovery(context, scope) }
}

/** Opens the app settings, where permissions can be changed. */
fun openAppSettings(context: android.content.Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

/**
 * List of discovered robots plus manual entry. Shared by onboarding and [SetupView]; the owner starts and
 * stops discovery.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RobotSetupList(
    discovery: RobotDiscovery,
    navigate: (RobotSetupDestination) -> Unit,
    onBack: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    /** Closes setup after an existing robot received a new address. */
    finish: (() -> Unit)? = null,
) {
    val store = LocalRobotStore.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var updatingRobotID by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<UiText?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }
    /** Awaits confirmation before stored credentials are sent to a new address. */
    var pendingAddressChange by remember { mutableStateOf<Pair<RobotProfile, DiscoveredRobot>?>(null) }

    // If access was granted later in Settings, discovery restarts.
    LifecycleResumeEffect(discovery) {
        if (discovery.status == RobotDiscovery.Status.Denied && LocalNetworkAccess.isGranted(context)) discovery.restart()
        onPauseOrDispose { }
    }

    // Manually added robots receive their Valetudo ID once discovery finds them at their address, so they
    // stay recognizable after an IP address change.
    LaunchedEffect(discovery.robots) {
        for (robot in discovery.robots) {
            val valetudoID = robot.valetudoID ?: continue
            val match = store.match(robot) ?: continue
            if (match.robot.valetudoID == null) store.linkValetudoID(valetudoID, match.robot.id)
        }
    }

    /** Adopts the new address of a known robot once it is reachable. */
    suspend fun updateAddress(profile: RobotProfile, robot: DiscoveredRobot) {
        val address = robot.address ?: return
        updatingRobotID = robot.id
        try {
            val current = store.configuration(profile)
            val configuration = RobotConfiguration(address, current.username, current.password)
            configuration.verify()
            store.updateRobot(profile.id, configuration)
            store.select(profile.id)
            finish?.invoke()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            errorMessage = error.valetudoDisplayDescription
        } finally {
            updatingRobotID = null
        }
    }

    KyklopScreen(
        title = stringResource(R.string.setup_addRobot_title),
        onBack = onBack,
        navigationIcon = {
            if (onClose != null) {
                IconButton(onClick = onClose) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.common_cancel))
                }
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                isRefreshing = true
                discovery.restart()
                isRefreshing = false
            },
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionHeader(stringResource(R.string.setup_discovery_section))
                        if (discovery.status == RobotDiscovery.Status.Searching && discovery.robots.isNotEmpty()) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        }
                    }
                }
                when (val status = discovery.status) {
                    RobotDiscovery.Status.Denied -> item {
                        StatusMessage(
                            title = stringResource(R.string.setup_discovery_denied_title),
                            message = stringResource(R.string.setup_discovery_denied_message_android),
                            icon = R.drawable.ic_signal_disconnected,
                        )
                        TextButton(onClick = { openAppSettings(context) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text(stringResource(R.string.setup_discovery_openSettings_android))
                        }
                    }
                    RobotDiscovery.Status.NoLocalNetwork -> item {
                        StatusMessage(
                            title = stringResource(R.string.setup_discovery_noWiFi_title),
                            message = stringResource(R.string.setup_discovery_noWiFi_message),
                            icon = R.drawable.ic_wifi_off,
                        )
                    }
                    is RobotDiscovery.Status.Failed -> item {
                        StatusMessage(
                            title = stringResource(R.string.setup_discovery_failed_title),
                            message = status.message.asString(),
                            icon = R.drawable.ic_warning,
                        )
                        TextButton(onClick = discovery::restart, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text(stringResource(R.string.common_retry))
                        }
                    }
                    RobotDiscovery.Status.Idle, RobotDiscovery.Status.Searching ->
                        if (discovery.robots.isEmpty()) {
                            item {
                                if (discovery.hasSearchedLongEnough) {
                                    StatusMessage(
                                        title = stringResource(R.string.setup_discovery_empty_title),
                                        message = stringResource(R.string.setup_discovery_empty_message),
                                        icon = R.drawable.ic_search,
                                    )
                                    TextButton(onClick = discovery::restart, modifier = Modifier.padding(horizontal = 8.dp)) {
                                        Text(stringResource(R.string.setup_discovery_searchAgain))
                                    }
                                } else {
                                    ProgressRow(stringResource(R.string.setup_discovery_searching))
                                }
                            }
                        } else {
                            items(discovery.robots, key = { it.id }) { robot ->
                                DiscoveredRobotRow(
                                    robot = robot,
                                    isUpdating = updatingRobotID == robot.id,
                                    isAnyUpdating = updatingRobotID != null,
                                    onOpen = { navigate(RobotSetupDestination.Discovered(robot)) },
                                    onUpdateAddress = { profile ->
                                        if (store.configuration(profile).password.isEmpty()) {
                                            scope.launch { updateAddress(profile, robot) }
                                        } else {
                                            pendingAddressChange = profile to robot
                                        }
                                    },
                                )
                            }
                        }
                }
                item { SectionFooter(stringResource(R.string.setup_discovery_footer)) }
                item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
                item {
                    OptionRow(
                        title = stringResource(R.string.setup_manual_title),
                        icon = R.drawable.ic_keyboard,
                        onClick = { navigate(RobotSetupDestination.Manual) },
                        navigates = true,
                    )
                }
                item { SectionFooter(stringResource(R.string.setup_manual_footer)) }
            }
        }
    }

    ErrorAlert(stringResource(R.string.setup_connectionFailed_title), errorMessage) { errorMessage = null }

    // The mDNS ID is not secret; another device could use it to impersonate this robot. The confirmation
    // shows where the credentials will be sent.
    pendingAddressChange?.let { (profile, robot) ->
        val newAddress = robot.host ?: robot.address ?: ""
        val oldAddress = profile.address.toHttpUrlOrNull()?.host ?: profile.address
        AlertDialog(
            onDismissRequest = { pendingAddressChange = null },
            title = { Text(stringResource(R.string.setup_discovery_updateAddress_confirmation_title, newAddress)) },
            text = { Text(stringResource(R.string.setup_discovery_updateAddress_confirmation_message, oldAddress)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingAddressChange = null
                    scope.launch { updateAddress(profile, robot) }
                }) { Text(stringResource(R.string.setup_discovery_updateAddress_confirmation_action)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingAddressChange = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

/** Row for a discovered robot; known robots are marked and can be updated to a new address. */
@Composable
private fun DiscoveredRobotRow(
    robot: DiscoveredRobot,
    isUpdating: Boolean,
    isAnyUpdating: Boolean,
    onOpen: () -> Unit,
    onUpdateAddress: (RobotProfile) -> Unit,
) {
    val store = LocalRobotStore.current
    val subtitle = listOfNotNull(robot.host, robot.version?.let { "Valetudo $it" }).joinToString(" · ")
    val match = store.match(robot)
    when {
        match != null && match.addressMatches -> OptionRow(
            title = robot.title,
            subtitle = subtitle,
            icon = R.drawable.ic_vacuum_2_fill1,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(painterResource(R.drawable.ic_check_circle_fill1), contentDescription = null)
                    Text(stringResource(R.string.setup_discovery_added))
                }
            },
        )
        match != null -> OptionRow(
            title = store.title(match.robot).asString(),
            subtitle = stringResource(R.string.setup_discovery_newAddress, robot.host ?: ""),
            icon = R.drawable.ic_vacuum_2_fill1,
            tint = LocalStatusColors.current.warning,
            onClick = if (isAnyUpdating) null else ({ onUpdateAddress(match.robot) }),
            trailing = {
                if (isUpdating) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.setup_discovery_updateAddress), color = MaterialTheme.colorScheme.primary)
                }
            },
        )
        robot.address == null -> OptionRow(
            title = robot.title,
            subtitle = subtitle.ifEmpty { stringResource(R.string.setup_discovery_resolving) },
            icon = R.drawable.ic_vacuum_2_fill1,
            trailing = { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) },
        )
        else -> OptionRow(title = robot.title, subtitle = subtitle, icon = R.drawable.ic_vacuum_2_fill1, onClick = onOpen, navigates = true)
    }
}

/** Centered status text with an icon, e.g. while searching or when no robot was found. */
@Composable
private fun StatusMessage(title: String, message: String, icon: Int) {
    OptionRow(title = title, subtitle = message, icon = icon)
}

/** Connection settings for a discovered or manually entered robot. */
@Composable
fun RobotConnectionForm(
    discoveredRobot: DiscoveredRobot?,
    completeSetup: (NewRobot) -> Unit,
    onBack: () -> Unit,
) {
    var address by rememberSaveable { mutableStateOf(discoveredRobot?.address ?: "") }
    var customName by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var isConnecting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<UiText?>(null) }
    val scope = rememberCoroutineScope()
    val configuration = RobotConfiguration.entered(address, username, password)

    fun connect() = scope.launch {
        isConnecting = true
        errorMessage = null
        try {
            configuration.verify()
            completeSetup(
                NewRobot(
                    configuration = configuration,
                    customName = customName.trim(),
                    // The ID only applies as long as the discovered address was not changed.
                    valetudoID = if (configuration.address == discoveredRobot?.address) discoveredRobot.valetudoID else null,
                ),
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            errorMessage = error.valetudoDisplayDescription
        } finally {
            isConnecting = false
        }
    }

    KyklopScreen(
        title = discoveredRobot?.title ?: stringResource(R.string.setup_manual_navigationTitle),
        onBack = if (isConnecting) null else onBack,
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .readableWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                FormHeader(discoveredRobot)
                RobotConnectionFields(
                    address = address,
                    onAddressChange = { address = it },
                    username = username,
                    onUsernameChange = { username = it },
                    password = password,
                    onPasswordChange = { password = it },
                    footer = stringResource(R.string.setup_network_footer),
                )
                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it },
                    label = { Text(stringResource(R.string.robotInfo_name)) },
                    placeholder = {
                        Text(discoveredRobot?.modelName ?: stringResource(R.string.robotInfo_name_placeholder))
                    },
                    supportingText = { Text(stringResource(R.string.robot_connectionAndName_name_explanation)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { connect() },
                    enabled = configuration.isAddressValid && !isConnecting,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (isConnecting) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.setup_connect))
                    }
                }
            }
        }
    }

    ErrorAlert(stringResource(R.string.setup_connectionFailed_title), errorMessage) { errorMessage = null }
}

/** Header of the connection form with artwork and, for discovered robots, their name. */
@Composable
private fun FormHeader(discoveredRobot: DiscoveredRobot?) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (discoveredRobot != null) {
            Icon(
                painterResource(R.drawable.ic_vacuum_2_fill1),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp),
            )
            Text(discoveredRobot.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                stringResource(R.string.setup_discovered_instructions),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        } else {
            Image(painterResource(R.drawable.kyklop_blue), contentDescription = null, modifier = Modifier.size(58.dp))
            Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                stringResource(R.string.setup_address_instructions),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Input fields for address and sign-in, shared by setup and editing an existing robot. */
@Composable
fun RobotConnectionFields(
    address: String,
    onAddressChange: (String) -> Unit,
    username: String,
    onUsernameChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    footer: String,
) {
    var showsPassword by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.setup_robot_section), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        OutlinedTextField(
            value = address,
            onValueChange = onAddressChange,
            label = { Text(stringResource(R.string.robot_connectionAndName_address)) },
            placeholder = { Text(stringResource(R.string.setup_address_placeholder)) },
            supportingText = { Text(footer) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.setup_credentials_section), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        OutlinedTextField(
            value = username,
            onValueChange = onUsernameChange,
            label = { Text(stringResource(R.string.setup_username)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Username },
        )
        // Secure password field: hides the input and only briefly shows the last typed character.
        val passwordState = rememberTextFieldState(password)
        LaunchedEffect(passwordState) {
            snapshotFlow { passwordState.text.toString() }.collect { if (it != password) onPasswordChange(it) }
        }
        OutlinedSecureTextField(
            state = passwordState,
            label = { Text(stringResource(R.string.setup_password)) },
            textObfuscationMode = if (showsPassword) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
            trailingIcon = {
                IconButton(onClick = { showsPassword = !showsPassword }) {
                    Icon(
                        painterResource(if (showsPassword) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                        contentDescription = stringResource(R.string.setup_password_show_android),
                    )
                }
            },
            // Valetudo only offers HTTP Basic Auth.
            supportingText = { Text(stringResource(R.string.setup_credentials_footer)) },
            modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
        )
    }
}

/** Takes form input; address and user name are trimmed of surrounding whitespace. */
fun RobotConfiguration.Companion.entered(address: String, username: String, password: String) =
    RobotConfiguration(address.trim(), username.trim(), password)

/**
 * As in iOS, the address must contain a scheme (http/https) and a host. Credentials in the address
 * (`http://user:pass@host`) are not allowed: the address is stored unencrypted in the settings and is used
 * for the link to the web interface.
 */
val RobotConfiguration.isAddressValid: Boolean
    get() {
        val scheme = address.substringBefore("://", "").lowercase()
        if (scheme !in listOf("http", "https")) return false
        val url = address.toHttpUrlOrNull() ?: return false
        return url.host.isNotEmpty() && url.username.isEmpty() && url.password.isEmpty()
    }

/** Checks that the robot is reachable with these settings and sign-in succeeds. */
suspend fun RobotConfiguration.verify() {
    ValetudoClient().fetchSnapshot(this)
}
