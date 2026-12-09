package com.nlhaiuy.asplayer

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

/** 图片缓存：封面落盘保存 30 天，不再因为服务器没给缓存头而每次重新下载。 */
class AsplayerApp : Application(), SingletonImageLoader.Factory {
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val keep = Interceptor { chain ->
            chain.proceed(chain.request()).newBuilder()
                .removeHeader("Pragma")
                .header("Cache-Control", "public, max-age=2592000")
                .build()
        }
        // japaneseasmr 的图片域名没有来源页就返回 403
        val referer = Interceptor { chain ->
            val request = chain.request()
            chain.proceed(
                if (com.nlhaiuy.asplayer.core.Japanese.isMediaHost(request.url.host))
                    request.newBuilder().header("Referer", com.nlhaiuy.asplayer.core.Japanese.REFERER).build()
                else request
            )
        }
        return ImageLoader.Builder(context)
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("images").toOkioPath())
                    .maxSizeBytes(512L * 1024 * 1024)
                    .build()
            }
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { OkHttpClient.Builder().addInterceptor(referer).addNetworkInterceptor(keep).build() }))
            }
            .build()
    }
}
