package com.nlhaiuy.asplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.nlhaiuy.asplayer.ui.loadCoverSeed
import kotlinx.coroutines.delay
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
            val playbackState by playback.uiState.collectAsStateWithLifecycle()
            val settings = libraryState.settings
            // 封面取色：种子色状态。冷启动首帧用持久化的最近一色（Sona 同做法），
            // 播放状态恢复后按当前封面重新取色；无播放/无封面/视频回退壁纸动态色。
            val store = (application as AsplayerApp).container.store
            var coverSeed by remember {
                mutableStateOf(store.lastCoverSeed.takeIf { it != 0 })
            }
            val track = playbackState.playerState.track
            // 与播放器/迷你栏同一封面来源（coverOf），取色封面与显示封面一致
            val coverUri = track?.let { library.coverOf(it.uri) }
            val context = LocalContext.current
            LaunchedEffect(coverUri, settings.coverColor, playbackState.resolved, playbackState.hasVideo, track == null) {
                if (!settings.coverColor) return@LaunchedEffect
                // 播放状态未恢复前保留持久化种子作首帧，不闪壁纸色
                if (!playbackState.resolved) return@LaunchedEffect
                if (track == null || playbackState.hasVideo || coverUri == null) {
                    coverSeed = null
                    return@LaunchedEffect
                }
                // 延迟到封面切换动画（300ms）之后再应用，避开抢帧（Sona slide+100ms 的做法）
                delay(400)
                val seed = loadCoverSeed(context, coverUri)
                coverSeed = seed
                if (seed != null) store.lastCoverSeed = seed
            }
            AppTheme(
                settings.theme,
                settings.fontScale.factor,
                coverSeed = coverSeed,
                coverColorEnabled = settings.coverColor,
            ) {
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
