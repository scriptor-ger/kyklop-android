// Shows available Valetudo updates and starts their installation. A sheet in iOS, a screen on Android.
// iOS counterpart: Optionen/ValetudoUpdateView.swift.

package de.moritzclauss.kyklop.optionen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import de.moritzclauss.kyklop.main.OptionRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.ErrorAlert
import de.moritzclauss.kyklop.main.KyklopScreen
import de.moritzclauss.kyklop.main.LabeledContent
import de.moritzclauss.kyklop.main.SectionFooter
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.SectionHeader
import de.moritzclauss.kyklop.reinigung.RefreshableList
import kotlinx.coroutines.launch

/** Valetudo updater: current and next version, changelog, check and install. */
@Composable
fun ValetudoUpdateView(connection: RobotConnection, onOpenChangelog: () -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    /** Set when an installation is started from this view and reset when the view disappears. */
    var showsUpdateInProgressMessage by remember { mutableStateOf(false) }
    var showsInstallConfirmation by remember { mutableStateOf(false) }

    KyklopScreen(
        title = stringResource(R.string.updater_title),
        onBack = onBack,
        actions = {
            IconButton(
                onClick = { scope.launch { connection.checkForValetudoUpdate() } },
                enabled = !connection.isCheckingForUpdate && !connection.isInstallingUpdate,
            ) {
                if (connection.isCheckingForUpdate) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(painterResource(R.drawable.ic_refresh), contentDescription = stringResource(R.string.updater_check_action))
                }
            }
        },
    ) { padding ->
        RefreshableList(onRefresh = connection::checkForValetudoUpdate, modifier = Modifier.padding(padding)) {
            item { SectionHeader(stringResource(R.string.updater_versions_section)) }
            item { LabeledContent(stringResource(R.string.updater_currentVersion), connection.valetudoVersion ?: "–") }
            item { LabeledContent(stringResource(R.string.updater_nextVersion), connection.nextValetudoVersion ?: "–") }
            item { SectionFooter(stringResource(R.string.updater_versions_footer)) }

            when {
                showsUpdateInProgressMessage && connection.isWaitingForUpdateRestart -> item {
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.updater_install_waiting))
                    }
                }
                connection.isValetudoUpdateAvailable -> {
                    item {
                        Text(
                            stringResource(R.string.updater_changelog_warning),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    // The changelog comes from the robot itself; a link to the GitHub release page would not
                    // fit nightly builds, which have none.
                    if (!connection.nextValetudoChangelog.isNullOrBlank()) {
                        item {
                            OptionRow(
                                title = stringResource(R.string.updater_changelog_open),
                                icon = R.drawable.ic_description,
                                onClick = onOpenChangelog,
                                navigates = true,
                            )
                        }
                    }
                    item {
                        Button(
                            onClick = { showsInstallConfirmation = true },
                            enabled = !connection.isInstallingUpdate,
                            modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 48.dp),
                        ) {
                            if (connection.isInstallingUpdate) {
                                CircularProgressIndicator(Modifier.size(18.dp).padding(end = 8.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(painterResource(R.drawable.ic_download), contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                            }
                            Text(stringResource(R.string.updater_install_action))
                        }
                    }
                }
                // The message stays visible during the check, with the spinner to its right.
                else -> item {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.updater_noneKnown_message),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (connection.isCheckingForUpdate) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }
        }
    }

    // An update cannot be undone, so it asks for confirmation first, as when removing a robot.
    if (showsInstallConfirmation) {
        val version = connection.nextValetudoVersion
        AlertDialog(
            onDismissRequest = { showsInstallConfirmation = false },
            title = {
                Text(
                    if (version != null) {
                        stringResource(R.string.updater_install_confirmation_title, version)
                    } else {
                        stringResource(R.string.updater_install_confirmation_titleWithoutVersion)
                    },
                )
            },
            text = { Text(stringResource(R.string.updater_install_confirmation_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showsInstallConfirmation = false
                    showsUpdateInProgressMessage = true
                    scope.launch { connection.installValetudoUpdate() }
                }) { Text(stringResource(R.string.updater_install_confirmation_action)) }
            },
            dismissButton = {
                TextButton(onClick = { showsInstallConfirmation = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }

    ErrorAlert(stringResource(R.string.updater_title), connection.updaterErrorMessage, connection::dismissUpdaterError)
}

/**
 * Shows the changelog the robot provides for the update. Valetudo writes it in Markdown; headings and list
 * items are recognized per line, bold, italic, code and links within the text.
 */
@Composable
fun ValetudoChangelogView(changelog: String, onBack: () -> Unit) {
    KyklopScreen(title = stringResource(R.string.updater_changelog_title), onBack = onBack) { padding ->
        SelectionContainer(Modifier.padding(padding).fillMaxSize()) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                changelog.lines().forEach { line -> ChangelogLine(line) }
            }
        }
    }
}

/** One changelog line rendered as heading, list item or paragraph. */
@Composable
private fun ChangelogLine(line: String) {
    val trimmed = line.trim()
    val item = listOf("- ", "* ", "+ ").firstOrNull { trimmed.startsWith(it) }?.let { trimmed.removePrefix(it) }
    when {
        trimmed.startsWith("#") -> Text(
            inlineMarkdown(trimmed.trimStart('#')),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 8.dp).semantics { heading() },
        )
        item != null -> Row(
            // Indented sub-items remain recognizable as such.
            Modifier.padding(start = if (line.takeWhile { it == ' ' }.length >= 2) 20.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("•", modifier = Modifier.clearAndSetSemantics { })
            Text(inlineMarkdown(item), style = MaterialTheme.typography.bodyMedium)
        }
        trimmed.isNotEmpty() -> Text(inlineMarkdown(trimmed), style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Bold (`**`), italic (`*`, `_`), code (`` ` ``) and links (`[text](URL)`); everything else stays plain text.
 */
internal fun inlineMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    val source = text.trim()
    val pattern = Regex("""\*\*(.+?)\*\*|\*(.+?)\*|_(.+?)_|`(.+?)`|\[(.+?)]\((\S+?)\)""")
    var index = 0
    for (match in pattern.findAll(source)) {
        append(source.substring(index, match.range.first))
        val (bold, italic, underscore, code, linkText, url) = match.destructured
        when {
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(bold) }
            italic.isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(italic) }
            underscore.isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(underscore) }
            code.isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(code) }
            // The text comes from the robot; only web links become clickable, other schemes stay text.
            url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true) ->
                withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline)))) {
                    append(linkText)
                }
            else -> append(linkText)
        }
        index = match.range.last + 1
    }
    append(source.substring(index))
}
