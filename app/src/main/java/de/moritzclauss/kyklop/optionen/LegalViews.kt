// Shows the app's privacy policy, legal notice and licenses.
// iOS counterpart: Optionen/LegalViews.swift.

package de.moritzclauss.kyklop.optionen

import androidx.compose.foundation.layout.Column
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItem
import androidx.compose.ui.text.font.FontFamily
import de.moritzclauss.kyklop.BuildConfig
import de.moritzclauss.kyklop.main.NavigationChevron
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.KyklopScreen
import de.moritzclauss.kyklop.main.LabeledContent
import de.moritzclauss.kyklop.main.SectionHeader
import kotlinx.serialization.Serializable

/**
 * Provider details for the in-app legal notice. Only used by builds with a different application ID (forks);
 * the official app opens `BuildConfig.LEGAL_NOTICE_URL` instead. The values come from `legal.properties` at
 * build time (ignored by Git; iOS: Config/Local.xcconfig). Without values, placeholders appear; an empty
 * value hides the row.
 */
private object LegalInfo {
    val name = BuildConfig.LEGAL_NAME ?: "[First and Last Name]"
    val addressLines = listOf(
        BuildConfig.LEGAL_ADDRESS_LINE_1 ?: "[Street and Number]",
        BuildConfig.LEGAL_ADDRESS_LINE_2 ?: "[Postal Code and City]",
        BuildConfig.LEGAL_ADDRESS_LINE_3 ?: "[Country]",
        BuildConfig.LEGAL_ADDRESS_LINE_4 ?: "",
    ).filter { it.isNotEmpty() }
    val email = BuildConfig.LEGAL_EMAIL ?: "[Email Address]"
    /** Optional; the row is omitted when empty. */
    val phone = BuildConfig.LEGAL_PHONE ?: ""
    /** Google privacy policy in the language the app is currently running in. */
    fun googlePrivacyURL(language: String) = "https://policies.google.com/privacy?hl=${if (language == "de") "de" else "en"}"
    const val GITHUB_PRIVACY_URL = "https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement"
}

/** The app's privacy policy. */
@Composable
fun PrivacyPolicyView(onBack: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    KyklopScreen(title = stringResource(R.string.legal_privacy_title), onBack = onBack) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            section(R.string.legal_privacy_overview_title, R.string.legal_privacy_overview_text)
            // Android stores the password via the Keystore instead of the keychain and discovers robots via
            // mDNS.
            section(R.string.legal_privacy_robot_title, R.string.legal_privacy_robot_text_android)
            // Android backs up via the Google account; the password is excluded (iOS: iCloud).
            section(R.string.legal_privacy_backup_title_android, R.string.legal_privacy_backup_text_android)
            item {
                val privacyURL = googlePrivacyURL()
                TextButton(onClick = { uriHandler.openUri(privacyURL) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.legal_privacy_backup_link_android))
                }
            }
            section(R.string.legal_privacy_http_title, R.string.legal_privacy_http_text)
            section(R.string.legal_privacy_github_title, R.string.legal_privacy_github_text)
            item {
                TextButton(onClick = { uriHandler.openUri(LegalInfo.GITHUB_PRIVACY_URL) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.legal_privacy_github_link))
                }
            }
            section(R.string.legal_privacy_links_title, R.string.legal_privacy_links_text)
            section(R.string.legal_privacy_contact_title, R.string.legal_privacy_contact_text)
        }
    }
}

/** Legal notice (Impressum) required by German law, for builds without a web legal notice. */
@Composable
fun LegalNoticeView(onBack: () -> Unit) {
    KyklopScreen(title = stringResource(R.string.legal_notice_title), onBack = onBack) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            item { SectionHeader(stringResource(R.string.legal_notice_provider_section)) }
            item {
                SelectionContainer {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(LegalInfo.name, style = MaterialTheme.typography.bodyLarge)
                        LegalInfo.addressLines.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
                    }
                }
            }
            item { SectionHeader(stringResource(R.string.legal_notice_contact_section)) }
            item { SelectionContainer { LabeledContent(stringResource(R.string.legal_notice_email), LegalInfo.email) } }
            if (LegalInfo.phone.isNotEmpty()) {
                item { SelectionContainer { LabeledContent(stringResource(R.string.legal_notice_phone), LegalInfo.phone) } }
            }
        }
    }
}

/** The app's license and the license notices of included third-party components. */
@Composable
fun LicensesView(onOpenLicense: (ThirdPartyLicense) -> Unit, onBack: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    KyklopScreen(title = stringResource(R.string.legal_licenses_title), onBack = onBack) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            item { SectionHeader(stringResource(R.string.robot_kyklop_section)) }
            item {
                Text(
                    stringResource(R.string.legal_licenses_app_text),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            item {
                TextButton(onClick = { uriHandler.openUri(APACHE_LICENSE_URL) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.legal_licenses_app_link))
                }
            }
            item { SectionHeader(stringResource(R.string.legal_licenses_thirdParty_section)) }
            ThirdPartyLicense.entries.forEach { license ->
                item {
                    ListItem(
                        supportingContent = { Text(stringResource(license.usage)) },
                        trailingContent = { NavigationChevron() },
                        modifier = Modifier.clickable { onOpenLicense(license) },
                    ) { Text(license.title) }
                }
            }
            // Android only: Material Symbols and libraries are licensed under the Apache License 2.0.
            item {
                ListItem(
                    supportingContent = { Text(stringResource(R.string.legal_licenses_materialSymbols_usage_android)) },
                    trailingContent = { Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null) },
                    modifier = Modifier.clickable { uriHandler.openUri(APACHE_LICENSE_URL) },
                ) { Text("Material Symbols") }
            }
            item {
                ListItem(
                    supportingContent = { Text(stringResource(R.string.legal_licenses_libraries_usage_android)) },
                    trailingContent = { Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null) },
                    modifier = Modifier.clickable { uriHandler.openUri(APACHE_LICENSE_URL) },
                ) { Text(stringResource(R.string.legal_licenses_libraries_android)) }
            }
        }
    }
}

/** Shows a license text unchanged and untranslated. */
@Composable
fun LicenseTextView(license: ThirdPartyLicense, onBack: () -> Unit) {
    KyklopScreen(title = license.title, onBack = onBack) { padding ->
        SelectionContainer(Modifier.padding(padding).fillMaxSize()) {
            Text(
                license.text,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            )
        }
    }
}

// License text of the app and of components without their own text in the app.
private const val APACHE_LICENSE_URL = "https://www.apache.org/licenses/LICENSE-2.0"
/**
 * Third-party licenses with their own text in the app. Wording as in THIRD_PARTY_NOTICES.md; line breaks
 * within paragraphs are removed for flowing text.
 */
@Serializable
enum class ThirdPartyLicense(val title: String, @StringRes val usage: Int) {
    EnergyIcons("Energy Icons", R.string.legal_licenses_energyIcons_usage),
    Valetudo("Valetudo", R.string.legal_licenses_valetudo_usage),
    ;

    val text: String
        get() = when (this) {
            EnergyIcons -> ENERGY_ICONS_LICENSE
            Valetudo -> VALETUDO_LICENSE
        }
}

private val VALETUDO_LICENSE = """
    Copyright 2018 Sören Beye

    Source: https://github.com/Hypfer/Valetudo

    Titles and descriptions of the robot quirks are taken from Valetudo and were translated into German. The drawing order of the map follows the Valetudo renderer.

    Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance with the License. You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

    Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the specific language governing permissions and limitations under the License.
""".trimIndent()

private val ENERGY_ICONS_LICENSE = """
    MIT License

    Copyright (c) 2026 Sam Passmore (ItsSam)

    Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

    The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

    THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
""".trimIndent()

/** Section with a heading and body text. */
private fun LazyListScope.section(title: Int, text: Int) {
    item { SectionHeader(stringResource(title)) }
    item {
        Text(
            stringResource(text),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

/** Google privacy policy in the current app language. */
@Composable
private fun googlePrivacyURL(): String =
    LegalInfo.googlePrivacyURL(LocalConfiguration.current.locales[0].language)
