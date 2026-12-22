package com.nlhaiuy.asplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.ui.AppRoot
import com.nlhaiuy.asplayer.ui.AppTheme

class MainActivity : ComponentActivity() {
    private val playback: PlaybackViewModel by viewModels {
        PlaybackViewModel.factory((application as AsplayerApp).container)
    }
    private val online: OnlineViewModel by viewModels {
        OnlineViewModel.factory((application as AsplayerApp).container)
    }
    private val library: LibraryViewModel by viewModels {
        LibraryViewModel.factory((application as AsplayerApp).container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 官方要求：installSplashScreen 必须在 super.onCreate() 之前调用
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val libraryState by library.uiState.collectAsStateWithLifecycle()
            AppTheme(libraryState.settings.theme, libraryState.settings.fontScale.factor) {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalUriHandler provides androidx.compose.runtime.remember { com.nlhaiuy.asplayer.ui.InAppBrowser(this@MainActivity) },
                ) { AppRoot(playback, online, library) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        playback.onForeground()
        library.onForeground()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            playback.onBackground()
            library.onBackground()
        }
    }
}
