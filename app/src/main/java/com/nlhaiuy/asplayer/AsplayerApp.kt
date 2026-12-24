package com.nlhaiuy.asplayer

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.nlhaiuy.asplayer.core.MediaReferer
import com.nlhaiuy.asplayer.data.AppContainer
import com.nlhaiuy.asplayer.data.ProcessStart
import com.nlhaiuy.asplayer.diagnostics.CrashLog
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

/**
 * 图片缓存（Coil，官方推荐的 Compose 图片方案）：封面落盘保存 30 天，
 * 不再因为服务器没给缓存头而每次重新下载。网络层走 OkHttp，带上站点需要的 Referer。
 */
class AsplayerApp : Application(), SingletonImageLoader.Factory {
    val container: AppContainer by lazy { AppContainer(this) }

    // 尽早安装：ContentProvider 和 Application 启动阶段的崩溃也要记下来
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // 进程启动时刻尽早落点：启动对账靠它区分上个进程残留与本进程新操作
        ProcessStart.atMillis
        // 官方用法：新 rememberBottomSheetState 默认 deterministic=true，半展开锚点
        // 固定半屏，短弹窗也只露一半；关掉后恢复旧 rememberModalBottomSheetState
        // 语义（内容短于半屏时按内容高展开）。须在任何弹窗组合前设置，故放这里。
        // 该 flag 是过渡开关，官方移除时需重新定弹窗展开语义，勿直接删这行了事。
        androidx.compose.material3.ComposeMaterial3Flags
            .isBottomSheetPartiallyExpandedDeterministicEnabled = false
        // 官方新 Snackbar 多行对齐布局（flag 默认关，未来移除后成默认）：
        // 引入官方 SnackbarHost 时一并打开，错误长文本对齐正确。
        androidx.compose.material3.ComposeMaterial3Flags
            .isSnackbarStylingFixEnabled = true
        CrashLog.install(base)
        DebugLog.init(base)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val keep = Interceptor { chain ->
            chain.proceed(chain.request()).newBuilder()
                .removeHeader("Pragma")
                .header("Cache-Control", "public, max-age=2592000")
                .build()
        }
        // JPASMR、ASMR18 的图片域名没有来源页就返回 403
        val referer = Interceptor { chain ->
            val request = chain.request()
            val origin = MediaReferer.forHost(request.url.host)
            chain.proceed(if (origin != null) request.newBuilder().header("Referer", origin).build() else request)
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(referer)
            .addNetworkInterceptor(keep)
            .build()
        return ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { client })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("images").toOkioPath())
                    .maxSizeBytes(512L * 1024 * 1024)
                    .build()
            }
            .build()
    }
}
