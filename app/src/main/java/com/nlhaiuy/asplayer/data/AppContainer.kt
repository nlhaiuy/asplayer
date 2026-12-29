package com.nlhaiuy.asplayer.data

import android.app.Application
import android.content.Context
import com.nlhaiuy.asplayer.playback.AudioCache
import com.nlhaiuy.asplayer.update.ReleaseClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 进程启动时刻（墙钟）：Application.attachBaseContext 第一时间触碰初始化，
 * 是本进程最早能拿到的时刻。启动对账（审计 9）以它为界：界前创建的
 * 未确认操作必是上个进程留下的，界后创建的必是本进程的乐观操作。
 */
object ProcessStart {
    val atMillis: Long = System.currentTimeMillis()
}

/**
 * 手动依赖注入容器（官方推荐的轻量方案）：应用级单例在这里组装，
 * ViewModel/服务从 Application 取，类之间靠构造参数注入，不再用 object 单例。
 *
 * 数据层按官方 UDF 分工：Repository 是各领域状态的单一数据源
 * （[SettingsRepository]/[AccountRepository]/[FavoritesRepository]/
 * [OnlineRepository]/[LibraryRepository]/[PlaybackRepository]），
 * ViewModel 订阅它们组装 UiState、转发界面事件。
 */
class AppContainer(context: Context) {
    private val app = context.applicationContext as Application

    /** 应用 Context，ViewModel factory 注入用。 */
    val application: Application get() = app

    /** 应用级作用域：Repository 的后台同步、站点浏览、播放状态都在这里跑。 */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        // 存储卷枚举（binder）启动时在 IO 预热进缓存，文件夹选择/设置组合期只读缓存
        appScope.launch(Dispatchers.IO) { Storage.volumes(app) }
    }

    val store: Store by lazy { Store(app) }
    val onlineDb: OnlineDb by lazy { OnlineDb.build(app) }
    val http: Http by lazy { Http(app) }
    val onlineClient: OnlineClient by lazy { OnlineClient(app, http) }
    val japaneseClient: JapaneseClient by lazy { JapaneseClient(app, http) }
    val emoeClient: EmoeClient by lazy { EmoeClient(app, http) { store.awaitSecrets(); store.emoeToken } }
    val sites: Sites by lazy { Sites(app, japaneseClient, http, emoeClient) }
    val workInfo: WorkInfoRepository by lazy { WorkInfoRepository(app, http, onlineDb) }
    val scanner: Scanner by lazy { Scanner() }
    val audioCache: AudioCache by lazy { AudioCache() }
    val releaseClient: ReleaseClient by lazy { ReleaseClient(app, http) }

    val settings: SettingsRepository by lazy { SettingsRepository(store) }
    val account: AccountRepository by lazy { AccountRepository(app, store, onlineClient) }
    val emoeAccount: EmoeAccountRepository by lazy { EmoeAccountRepository(app, store, emoeClient) }
    val favorites: FavoritesRepository by lazy {
        FavoritesRepository(app, store, onlineClient, account, settings, appScope)
    }
    val library: LibraryRepository by lazy { LibraryRepository(app, store, scanner, workInfo, onlineDb) }
    val online: OnlineRepository by lazy {
        OnlineRepository(
            app, store, onlineClient, japaneseClient, sites, onlineDb, settings, workInfo, appScope, emoeAccount,
            accountScope = { com.nlhaiuy.asplayer.core.AccountScope.of(account.host, account.current) },
        )
    }
    val subpacks: SubpackRepository by lazy { SubpackRepository(app, appScope, settings, http) }
    val playback: PlaybackRepository by lazy {
        PlaybackRepository(app, store, library, online, settings, scanner, releaseClient, appScope, subpacks)
    }
}
