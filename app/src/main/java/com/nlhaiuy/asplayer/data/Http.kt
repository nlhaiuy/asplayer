package com.nlhaiuy.asplayer.data

import android.content.Context
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** 全应用共用的 OkHttp 客户端（AppContainer 注入）；带官方磁盘缓存，各调用方按需用 newBuilder 调整超时。 */
class Http(context: Context) {
    val client: OkHttpClient = OkHttpClient.Builder()
        .cache(Cache(File(context.applicationContext.cacheDir, "http-cache"), 50L * 1024 * 1024))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun client(connectSeconds: Long, readSeconds: Long): OkHttpClient =
        client.newBuilder()
            .connectTimeout(connectSeconds, TimeUnit.SECONDS)
            .readTimeout(readSeconds, TimeUnit.SECONDS)
            .build()
}
