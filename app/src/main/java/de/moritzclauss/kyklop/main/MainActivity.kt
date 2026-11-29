// Entry point of the app.
// iOS counterpart: Main/MyApp.swift.

package de.moritzclauss.kyklop.main

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import de.moritzclauss.kyklop.ui.theme.KyklopTheme

/** The app's only activity; hosts the Compose interface. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val application = application as KyklopApplication
        // The splash screen stays until the stored settings are loaded.
        installSplashScreen().setKeepOnScreenCondition { !application.isReady }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            KyklopTheme {
                if (application.isReady) {
                    ContentView(application.robotStore, application.defaults)
                }
            }
        }
    }
}
