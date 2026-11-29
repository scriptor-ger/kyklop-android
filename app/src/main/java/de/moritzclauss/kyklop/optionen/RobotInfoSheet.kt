// Device information and statistics, naming the robot, changing its connection settings and removing its
// connection from the app.
// iOS counterpart: Optionen/RobotInfoSheet.swift.

package de.moritzclauss.kyklop.optionen

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.DestructiveConfirmation
import de.moritzclauss.kyklop.main.ErrorAlert
import de.moritzclauss.kyklop.main.KyklopScreen
import de.moritzclauss.kyklop.main.LabeledContent
import de.moritzclauss.kyklop.main.LocalRobotStore
import de.moritzclauss.kyklop.main.RobotConfiguration
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.RobotConnectionFields
import de.moritzclauss.kyklop.main.RobotStatistic
import de.moritzclauss.kyklop.main.SectionFooter
import de.moritzclauss.kyklop.main.SectionHeader
import de.moritzclauss.kyklop.main.UiText
import de.moritzclauss.kyklop.main.entered
import de.moritzclauss.kyklop.main.isAddressValid
import de.moritzclauss.kyklop.main.readableWidth
import de.moritzclauss.kyklop.main.valetudoDisplayDescription
import de.moritzclauss.kyklop.main.verify
import de.moritzclauss.kyklop.reinigung.RefreshableList
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Device information, statistics and connection management for the active robot. */
@Composable
fun RobotAboutView(connection: RobotConnection, removeRobot: () -> Unit, onEditConnection: () -> Unit, onBack: () -> Unit) {
    // Live values are only shown while connected; otherwise they could be stale.
    val isConnected = connection.errorMessage == null
    // Without a connection, statistics return nothing and the section would keep loading.
    val hasStatistics = isConnected && "TotalStatisticsCapability" in connection.controls.capabilities
    var showsRemoveConfirmation by remember { mutableStateOf(false) }

    // Runs again as soon as statistics become available, e.g. when the connection returns.
    LaunchedEffect(hasStatistics) { if (hasStatistics) connection.refreshTotalStatistics() }

    KyklopScreen(title = stringResource(R.string.robotInfo_about), onBack = onBack) { padding ->
        RefreshableList(
            onRefresh = {
                connection.refresh()
                if (hasStatistics) connection.refreshTotalStatistics()
            },
            modifier = Modifier.padding(padding),
        ) {
            item {
                OutlinedTextField(
                    value = connection.customName,
                    onValueChange = { connection.customName = it },
                    label = { Text(stringResource(R.string.robotInfo_name)) },
                    placeholder = { Text(stringResource(R.string.robotInfo_name_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
            item {
                LabeledContent(
                    stringResource(R.string.robotInfo_model),
                    (if (isConnected) connection.robotInfo?.modelName else null) ?: connection.lastKnownModelName ?: "–",
                )
            }
            item {
                LabeledContent(stringResource(R.string.robotInfo_manufacturer), (if (isConnected) connection.robotInfo?.manufacturer else null) ?: "–")
            }
            item {
                ListItem(
                    supportingContent = { Text(connection.configuration.address) },
                    trailingContent = { Icon(painterResource(R.drawable.ic_edit), contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onEditConnection),
                ) { Text(stringResource(R.string.robot_connectionAndName_address)) }
            }
            item {
                LabeledContent(stringResource(R.string.robotInfo_valetudoVersion), (if (isConnected) connection.valetudoVersion else null) ?: "–")
            }
            item {
                ListItem(
                    trailingContent = { Switch(checked = connection.isAutomaticUpdateCheckEnabled, onCheckedChange = null) },
                    modifier = Modifier.clickable(role = Role.Switch) {
                        connection.isAutomaticUpdateCheckEnabled = !connection.isAutomaticUpdateCheckEnabled
                    },
                ) { Text(stringResource(R.string.robotInfo_automaticUpdateCheck)) }
            }
            item { SectionFooter(stringResource(R.string.robotInfo_automaticUpdateCheck_footer)) }
            // The section is omitted if the robot provides no values.
            val statistics = connection.totalStatistics
            if (hasStatistics && statistics?.isEmpty() != true) {
                item { SectionHeader(stringResource(R.string.robotInfo_statistics_section)) }
                if (statistics == null) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(24.dp))
                        }
                    }
                } else {
                    statistics.forEach { statistic ->
                        item(key = statistic.id) { LabeledContent(statisticTitle(statistic.type), statisticValue(statistic)) }
                    }
                }
            }
            item {
                OutlinedButton(
                    onClick = { showsRemoveConfirmation = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) { Text(stringResource(R.string.robotInfo_connection_remove)) }
            }
        }
    }

    // Same confirmation style as resetting a consumable and deleting a routine.
    if (showsRemoveConfirmation) {
        DestructiveConfirmation(
            title = stringResource(R.string.robotInfo_connection_remove_confirmation_title),
            message = stringResource(R.string.robotInfo_connection_remove_confirmation_message),
            confirmTitle = stringResource(R.string.common_remove),
            onConfirm = removeRobot,
            onDismiss = { showsRemoveConfirmation = false },
        )
    }
}

/** Localized title of a Valetudo total statistic. */
@Composable
private fun statisticTitle(type: String): String = when (type) {
    "count" -> stringResource(R.string.robotInfo_statistics_cleanups)
    "time" -> stringResource(R.string.robotInfo_statistics_time)
    "area" -> stringResource(R.string.robotInfo_statistics_area)
    else -> type.replace("_", " ").replaceFirstChar { it.uppercase() }
}

/** Valetudo reports time in seconds and area in square centimeters. */
private fun statisticValue(statistic: RobotStatistic): String {
    val locale = Locale.getDefault()
    return when (statistic.type) {
        "count" -> NumberFormat.getIntegerInstance().format(statistic.value)
        "time" -> {
            // At most two abbreviated units out of days, hours and minutes.
            val totalMinutes = (statistic.value / 60).toLong()
            val parts = listOf(
                totalMinutes / 1_440 to MeasureUnit.DAY,
                totalMinutes % 1_440 / 60 to MeasureUnit.HOUR,
                totalMinutes % 60 to MeasureUnit.MINUTE,
            ).dropWhile { it.first == 0L }.take(2).filter { it.first > 0 }
                .ifEmpty { listOf(0L to MeasureUnit.MINUTE) }
            MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT)
                .formatMeasures(*parts.map { Measure(it.first, it.second) }.toTypedArray())
        }
        "area" -> {
            // Whole square meters, as in iOS.
            val number = android.icu.text.NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 0 }
            MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT, number)
                .format(Measure(statistic.value / 10_000, MeasureUnit.SQUARE_METER))
        }
        else -> NumberFormat.getNumberInstance().format(statistic.value)
    }
}

/**
 * Edits a robot's address and sign-in. Only settings that pass the connection check are saved, as during
 * initial setup.
 */
@Composable
fun RobotConnectionEditView(connection: RobotConnection, onBack: () -> Unit) {
    val store = LocalRobotStore.current
    val original = connection.configuration
    val scope = rememberCoroutineScope()
    var address by rememberSaveable { mutableStateOf(original.address) }
    var username by rememberSaveable { mutableStateOf(original.username) }
    var password by rememberSaveable { mutableStateOf(original.password) }
    var isVerifying by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<UiText?>(null) }
    val configuration = RobotConfiguration.entered(address, username, password)

    KyklopScreen(
        title = stringResource(R.string.robot_connectionAndName_address),
        // The view stays in place during verification so no result is applied unnoticed after leaving it.
        onBack = if (isVerifying) null else onBack,
        actions = {
            if (isVerifying) {
                CircularProgressIndicator(Modifier.size(24.dp).padding(end = 8.dp))
            } else {
                IconButton(
                    onClick = {
                        scope.launch {
                            isVerifying = true
                            errorMessage = null
                            try {
                                configuration.verify()
                                // The main interface is then rebuilt with the new settings.
                                store.updateRobot(connection.robotID, configuration)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                errorMessage = error.valetudoDisplayDescription
                            } finally {
                                isVerifying = false
                            }
                        }
                    },
                    enabled = configuration.isAddressValid && configuration != original,
                ) {
                    Icon(painterResource(R.drawable.ic_check), contentDescription = stringResource(R.string.common_done))
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.readableWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
                RobotConnectionFields(
                    address = address,
                    onAddressChange = { address = it },
                    username = username,
                    onUsernameChange = { username = it },
                    password = password,
                    onPasswordChange = { password = it },
                    footer = stringResource(R.string.robotInfo_connection_staticAddress_footer),
                )
            }
        }
    }

    ErrorAlert(stringResource(R.string.setup_connectionFailed_title), errorMessage) { errorMessage = null }
}
