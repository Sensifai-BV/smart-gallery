package com.smartgallery.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import com.smartgallery.app.data.preferences.UserPreferences
import com.smartgallery.app.ui.navigation.SmartGalleryNavGraph
import com.smartgallery.app.ui.onboarding.hasMediaAccess
import com.smartgallery.app.ui.theme.SmartGalleryTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var preferences: UserPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        
        setContent {
            SmartGalleryTheme {
                val onboardingDone by preferences.onboardingComplete.collectAsState(initial = null)
                
                if (onboardingDone != null) {
                    val startOnOnboarding = onboardingDone == false || !hasMediaAccess(this)
                    SmartGalleryNavGraph(
                        startOnOnboarding = startOnOnboarding
                    )
                }
            }
        }
    }
}
