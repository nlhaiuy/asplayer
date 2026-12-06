package com.nlhaiuy.asplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.nlhaiuy.asplayer.ui.AppRoot
import com.nlhaiuy.asplayer.ui.AppTheme

class MainActivity : ComponentActivity() {
    private val model: PlayerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme(model.settings.theme) {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalUriHandler provides androidx.compose.runtime.remember { com.nlhaiuy.asplayer.ui.InAppBrowser(this@MainActivity) },
                ) { AppRoot(model) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        model.onForeground()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) model.onBackground()
    }
}
