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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.nlhaiuy.asplayer.core.CoverSeedAction
import com.nlhaiuy.asplayer.core.CoverSeedDecision
import com.nlhaiuy.asplayer.ui.loadCoverSeed
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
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
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as AsplayerApp).container
        // 冷启动治本：启动屏只等主 prefs 灌入（设置/主题/字号/封面色真值），
        // secrets/sync/播放状态后台灌入、消费者异步刷新，不挡首帧。
        // 设置仓库可能已被播放服务在灌入前构造（初值是默认值）：首帧门控同时等
        // 主 prefs 灌入与设置换成磁盘真值，主题/字号/封面取色不闪默认值
        splash.setKeepOnScreenCondition {
            !container.store.ready.value || !container.settings.loaded.value
        }
        setContent {
            val ready by container.store.ready.collectAsState()
            val settingsLoaded by container.settings.loaded.collectAsState()
            // 主 prefs 灌入前不组合内容、不构造 ViewModel：设置空镜像不进首帧
            if (!ready || !settingsLoaded) return@setContent
            // 根部只收集切片（审计 18），整份 UiState 变化不让根部整树重组
            val librarySlice by library.rootSlice.collectAsStateWithLifecycle()
            val playbackSlice by playback.rootSlice.collectAsStateWithLifecycle()
            val settings = librarySlice.settings
            // 封面取色：种子色状态。冷启动首帧用持久化的最近一色（Sona 同做法），
            // 播放状态恢复后按当前封面重新取色；无播放/无封面/视频回退壁纸动态色。
            val store = container.store
            var coverSeed by remember {
                mutableStateOf(store.lastCoverSeed.takeIf { it != 0 })
            }
            val track = playbackSlice.track
            // 与播放器/迷你栏同一封面来源（coverOf），取色封面与显示封面一致
            val coverUri = track?.let { library.coverOf(it.uri) }
            val context = LocalContext.current
            // 全局或播放器任一选封面取色才需要种子
            val coverNeeded = settings.globalTheme == com.nlhaiuy.asplayer.data.GlobalThemeSource.COVER ||
                settings.playerTheme == com.nlhaiuy.asplayer.data.PlayerThemeSource.COVER
            LaunchedEffect(
                coverUri, coverNeeded, playbackSlice.resolved,
                playbackSlice.restoreSettled, playbackSlice.hasVideo, track == null,
            ) {
                // 恢复未落定时曲目/封面暂空只是未知：保留持久化种子，不发布中间
                // 壁纸主题色（冷启动封面色→主题色→封面色闪变的根源）；落定后
                // 确认无曲目/视频/无封面才回退，并清持久化种子防下次冷启动闪旧色
                when (CoverSeedDecision.decide(
                    coverColorEnabled = coverNeeded,
                    resolved = playbackSlice.resolved,
                    restoreSettled = playbackSlice.restoreSettled,
                    hasTrack = track != null,
                    hasVideo = playbackSlice.hasVideo,
                    coverUri = coverUri,
                )) {
                    CoverSeedAction.RETAIN -> return@LaunchedEffect
                    CoverSeedAction.CLEAR -> {
                        coverSeed = null
                        store.lastCoverSeed = 0
                        return@LaunchedEffect
                    }
                    CoverSeedAction.LOAD -> Unit
                }
                // 延迟到封面切换动画（300ms）之后再应用，避开抢帧（Sona slide+100ms 的做法）
                delay(400)
                val seed = loadCoverSeed(context, coverUri!!)
                coverSeed = seed
                store.lastCoverSeed = seed ?: 0
            }
            AppTheme(
                settings.theme,
                settings.fontScale.factor,
                coverSeed = coverSeed,
                globalSource = settings.globalTheme,
                seedColor = settings.seedColor,
                playerSource = settings.playerTheme,
            ) {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalUriHandler provides androidx.compose.runtime.remember { com.nlhaiuy.asplayer.ui.InAppBrowser(this@MainActivity) },
                ) { AppRoot(playback, online, library) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // 主 prefs 灌入前不触碰 ViewModel 委托；灌入完成后补一次前台通知
        val container = (application as AsplayerApp).container
        if (container.store.ready.value) {
            playback.onForeground()
            library.onForeground()
        } else {
            lifecycleScope.launch {
                container.store.awaitReady()
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    playback.onForeground()
                    library.onForeground()
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations &&
            (application as AsplayerApp).container.store.ready.value
        ) {
            playback.onBackground()
            library.onBackground()
        }
    }
}
