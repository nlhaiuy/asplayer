package com.nlhaiuy.asplayer.data

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** 全应用共用的 OkHttp 客户端；各调用方按需用 newBuilder 调整超时。 */
object Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun client(connectSeconds: Long, readSeconds: Long): OkHttpClient =
        client.newBuilder()
            .connectTimeout(connectSeconds, TimeUnit.SECONDS)
            .readTimeout(readSeconds, TimeUnit.SECONDS)
            .build()
}
