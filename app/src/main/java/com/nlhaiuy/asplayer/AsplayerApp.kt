package com.nlhaiuy.asplayer

import android.app.Application
import com.bumptech.glide.Glide
import com.bumptech.glide.GlideBuilder
import com.bumptech.glide.Registry
import com.bumptech.glide.integration.okhttp3.OkHttpUrlLoader
import com.bumptech.glide.load.engine.cache.InternalCacheDiskCacheFactory
import com.bumptech.glide.load.engine.cache.LruResourceCache
import com.bumptech.glide.load.model.GlideUrl
import com.nlhaiuy.asplayer.core.MediaReferer
import com.nlhaiuy.asplayer.data.AppContainer
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.InputStream

/**
 * 图片缓存（Glide）：封面落盘保存 30 天，不再因为服务器没给缓存头而每次重新下载。
 * 网络层走 OkHttp，带上站点需要的 Referer。
 */
class AsplayerApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        val keep = Interceptor { chain ->
            chain.proceed(chain.request()).newBuilder()
                .removeHeader("Pragma")
                .header("Cache-Control", "public, max-age=2592000")
                .build()
        }
        // japaneseasmr、asmr18 的图片域名没有来源页就返回 403
        val referer = Interceptor { chain ->
            val request = chain.request()
            val origin = MediaReferer.forHost(request.url.host)
            chain.proceed(if (origin != null) request.newBuilder().header("Referer", origin).build() else request)
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(referer)
            .addNetworkInterceptor(keep)
            .build()
        Glide.init(
            this,
            GlideBuilder()
                .setMemoryCache(LruResourceCache(64L * 1024 * 1024))
                .setDiskCache(InternalCacheDiskCacheFactory(this, "images", 512L * 1024 * 1024)),
        )
        Glide.get(this).registry.replace(
            GlideUrl::class.java,
            InputStream::class.java,
            OkHttpUrlLoader.Factory(client),
        )
    }
}
