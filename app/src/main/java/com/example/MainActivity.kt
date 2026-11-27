package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atoncode.app.AtonCodeApplication
import com.atoncode.app.core.ui.theme.AtonCodeTheme
import com.atoncode.app.data.preferences.UserPreferences
import com.atoncode.app.navigation.AtonNavHost

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val appContainer = (application as AtonCodeApplication).container

        setContent {
            val prefs by appContainer.preferencesRepository.preferencesFlow
                .collectAsStateWithLifecycle(initialValue = UserPreferences())

            AtonCodeTheme(themeMode = prefs.themeMode) {
                AtonNavHost(container = appContainer)
            }
        }
    }
}
