package com.nlhaiuy.asplayer.data

import android.content.Context
import com.nlhaiuy.asplayer.playback.AudioCache
import com.nlhaiuy.asplayer.update.ReleaseClient

/**
 * 手动依赖注入容器（官方推荐的轻量方案）：应用级单例在这里组装，
 * ViewModel/服务从 Application 取，类之间靠构造参数注入，不再用 object 单例。
 */
class AppContainer(context: Context) {
    private val app = context.applicationContext

    val store: Store by lazy { Store(app) }
    val onlineDb: OnlineDb by lazy { OnlineDb.build(app) }
    val http: Http by lazy { Http(app) }
    val onlineClient: OnlineClient by lazy { OnlineClient(http) }
    val japaneseClient: JapaneseClient by lazy { JapaneseClient(app, http) }
    val sites: Sites by lazy { Sites(japaneseClient) }
    val workInfo: WorkInfoRepository by lazy { WorkInfoRepository(http, onlineDb) }
    val library: LibraryRepository by lazy { LibraryRepository() }
    val scanner: Scanner by lazy { Scanner() }
    val audioCache: AudioCache by lazy { AudioCache() }
    val releaseClient: ReleaseClient by lazy { ReleaseClient(http) }
}
