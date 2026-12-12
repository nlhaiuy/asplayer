package com.nlhaiuy.asplayer.data

import android.content.Context

/**
 * 手动依赖注入容器（官方推荐的轻量方案）：应用级单例在这里组装，
 * ViewModel 从 Application 取，不再各自 new。
 */
class AppContainer(context: Context) {
    private val app = context.applicationContext

    val store: Store by lazy { Store(app) }
    val onlineDb: OnlineDb by lazy { OnlineDb.build(app) }
}
