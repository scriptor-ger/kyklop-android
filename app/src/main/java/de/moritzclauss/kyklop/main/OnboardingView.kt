// Guides through the very first setup: welcome, network access and adding the robot. Difference from iOS:
// before Android 17 there is no permission for the local network, so the network access page is skipped.
// iOS counterpart: Main/OnboardingView.swift.

package de.moritzclauss.kyklop.main

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.ui.theme.LocalStatusColors
import kotlinx.serialization.Serializable

/** Pages of the onboarding flow. */
@Serializable
internal sealed interface OnboardingStep : NavKey {
    @Serializable
    data object Welcome : OnboardingStep

    @Serializable
    data object NetworkAccess : OnboardingStep

    @Serializable
    data object AddRobot : OnboardingStep
}

/** Guides through the very first setup. */
@Composable
fun OnboardingView(completeSetup: (NewRobot) -> Unit) {
    // Shared discovery for network access and the robot list. It only starts on the "Add Robot" page so
    // nothing happens before it has been explained.
    val discovery = rememberRobotDiscovery()
    DisposableEffect(discovery) { onDispose { discovery.stop() } }
    val backStack = rememberNavBackStack(OnboardingStep.Welcome)
    val back: () -> Unit = { if (backStack.size > 1) backStack.removeLastOrNull() }

    KyklopNavDisplay(
        backStack = backStack,
        onBack = back,
        entryProvider = entryProvider {
            entry<OnboardingStep.Welcome> {
                WelcomePage {
                    backStack.add(
                        if (LocalNetworkAccess.permission != null) OnboardingStep.NetworkAccess else OnboardingStep.AddRobot,
                    )
                }
            }
            entry<OnboardingStep.NetworkAccess> {
                NetworkAccessPage { backStack.add(OnboardingStep.AddRobot) }
            }
            entry<OnboardingStep.AddRobot> {
                DisposableEffect(Unit) {
                    discovery.start()
                    onDispose { }
                }
                RobotSetupList(discovery = discovery, navigate = { backStack.add(it) }, onBack = back)
            }
            robotSetupEntries(completeSetup, back)
        },
    )
}

// Pages

/** Page 1: introduces the app's main features. */
@Composable
private fun WelcomePage(next: () -> Unit) {
    OnboardingPage(
        title = stringResource(R.string.onboarding_welcome_title),
        subtitle = stringResource(R.string.onboarding_welcome_subtitle),
        artwork = {
            Image(painterResource(R.drawable.kyklop_blue), contentDescription = null, modifier = Modifier.size(96.dp))
        },
        content = {
            OnboardingFeatureRow(
                icon = R.drawable.ic_smartphone,
                title = stringResource(R.string.onboarding_feature_simple_title),
                text = stringResource(R.string.onboarding_feature_simple_text_android),
            )
            OnboardingFeatureRow(
                icon = R.drawable.ic_shield_lock_fill1,
                title = stringResource(R.string.onboarding_feature_private_title),
                text = stringResource(R.string.onboarding_feature_private_text),
            )
            OnboardingFeatureRow(
                icon = R.drawable.ic_star_fill1,
                title = stringResource(R.string.onboarding_feature_favorites_title),
                text = stringResource(R.string.onboarding_feature_favorites_text),
            )
        },
        actions = {
            OnboardingPrimaryButton(stringResource(R.string.onboarding_continue), onClick = next)
        },
    )
}

/** Page 2: explains access to the local network and requests the permission. */
@Composable
private fun NetworkAccessPage(next: () -> Unit) {
    val context = LocalContext.current
    var hasRequested by rememberSaveable { mutableStateOf(false) }
    var isGranted by rememberSaveable { mutableStateOf(LocalNetworkAccess.isGranted(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasRequested = true
        isGranted = granted
        if (granted) next()
    }
    // Denial is tracked live: if access is granted later in Settings, the page lets the setup proceed.
    LifecycleResumeEffect(Unit) {
        isGranted = LocalNetworkAccess.isGranted(context)
        onPauseOrDispose { }
    }
    val isDenied = hasRequested && !isGranted

    OnboardingPage(
        title = stringResource(R.string.onboarding_network_title),
        subtitle = stringResource(R.string.onboarding_network_subtitle),
        artwork = {
            Icon(
                painterResource(if (isDenied) R.drawable.ic_signal_disconnected else R.drawable.ic_lan),
                contentDescription = null,
                tint = if (isDenied) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(64.dp),
            )
        },
        content = {
            if (isDenied) {
                OnboardingFeatureRow(
                    icon = R.drawable.ic_warning_fill1,
                    title = stringResource(R.string.onboarding_network_denied_title),
                    text = stringResource(R.string.onboarding_network_denied_text_android),
                    tint = LocalStatusColors.current.warning,
                )
            } else {
                OnboardingFeatureRow(
                    icon = R.drawable.ic_back_hand_fill1,
                    title = stringResource(R.string.onboarding_network_choice_title),
                    text = stringResource(R.string.onboarding_network_choice_text_android),
                )
            }
        },
        actions = {
            if (isDenied) {
                OnboardingPrimaryButton(stringResource(R.string.setup_discovery_openSettings_android)) {
                    openAppSettings(context)
                }
                TextButton(onClick = next, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.onboarding_network_continueAnyway))
                }
            } else {
                OnboardingPrimaryButton(stringResource(R.string.onboarding_continue)) {
                    // If access has already been granted, continue without asking.
                    val permission = LocalNetworkAccess.permission
                    if (permission == null || LocalNetworkAccess.isGranted(context)) next() else launcher.launch(permission)
                }
            }
        },
    )
}

// Building blocks

/**
 * Shared layout of the onboarding pages: artwork, title, content and actions pinned to the bottom. On wide
 * displays the content stays at a readable width.
 */
@Composable
private fun OnboardingPage(
    title: String,
    subtitle: String,
    artwork: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
    actions: @Composable ColumnScope.() -> Unit,
) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier
                        .widthIn(max = MAX_CONTENT_WIDTH)
                        .verticalScroll(rememberScrollState())
                        .padding(start = 28.dp, end = 28.dp, top = 48.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(36.dp),
                ) {
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        artwork()
                        Text(
                            title,
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(24.dp), content = content)
                }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier
                        .widthIn(max = MAX_CONTENT_WIDTH)
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = actions,
                )
            }
        }
    }
}

/** Maximum content width so text stays readable on wide displays. */
private val MAX_CONTENT_WIDTH = 540.dp

/** Icon with a title and explanatory text. */
@Composable
private fun OnboardingFeatureRow(
    @DrawableRes icon: Int,
    title: String,
    text: String,
    tint: Color = MaterialTheme.colorScheme.primary,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(36.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Full-width prominent button. */
@Composable
private fun OnboardingPrimaryButton(title: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}
