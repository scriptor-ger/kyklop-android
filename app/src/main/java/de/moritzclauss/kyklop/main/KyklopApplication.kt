// Holds the app-wide objects that iOS provides as singletons or environment values (UserDefaults, keychain,
// RobotStore).
// Android only, no iOS counterpart.

package de.moritzclauss.kyklop.main

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** DataStore file for the encrypted robot passwords, separate from the settings. */
private val Context.credentialsDataStore by preferencesDataStore(name = "credentials")

/**
 * Application class: creates settings, credential storage and robot store at process start and loads them in
 * the background.
 */
class KyklopApplication : Application() {
    /** Lives as long as the app process; used for saving and app-wide work. */
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var defaults: AppDefaults; private set
    lateinit var credentials: CredentialStore; private set
    lateinit var robotStore: RobotStore; private set

    /** `true` once the stored settings are loaded; until then the splash screen stays visible. */
    var isReady by mutableStateOf(false); private set

    override fun onCreate() {
        super.onCreate()
        val defaults = AppDefaults(this, applicationScope)
        val credentialStorage = AppDefaults(credentialsDataStore, applicationScope)
        applicationScope.launch {
            defaults.load()
            credentialStorage.load()
            this@KyklopApplication.defaults = defaults
            credentials = CredentialStore(credentialStorage, KeystoreCipher())
            robotStore = RobotStore(defaults, credentials)
            isReady = true
        }
    }
}
