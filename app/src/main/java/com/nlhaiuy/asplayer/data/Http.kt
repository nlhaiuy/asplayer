package com.nlhaiuy.asplayer.data

import android.content.Context
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** 全应用共用的 OkHttp 客户端（AppContainer 注入）；带官方磁盘缓存，各调用方按需用 newBuilder 调整超时。 */
class Http(context: Context) {
    val client: OkHttpClient = OkHttpClient.Builder()
        // 调试日志：只记方法/主机/路径/状态码/耗时，不记查询参数与请求头（无 token/密码）
        .addInterceptor { chain ->
            val request = chain.request()
            if (!DebugLog.enabled) return@addInterceptor chain.proceed(request)
            val start = System.nanoTime()
            try {
                val response = chain.proceed(request)
                val ms = (System.nanoTime() - start) / 1_000_000
                DebugLog.log("net") {
                    "${request.method} ${request.url.host}${request.url.encodedPath} -> ${response.code} ${ms}ms"
                }
                response
            } catch (e: Exception) {
                val ms = (System.nanoTime() - start) / 1_000_000
                DebugLog.log("net", "E") {
                    "${request.method} ${request.url.host}${request.url.encodedPath} 失败 ${ms}ms ${e.javaClass.simpleName}: ${e.message}"
                }
                throw e
            }
        }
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
