package com.nlhaiuy.asplayer.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/** 在线音频的磁盘缓存：听过的、预加载的都存在这里，最多 2 GB，超出后删最久没用的。 */
@OptIn(UnstableApi::class)
object AudioCache {
    private const val LIMIT = 2L * 1024 * 1024 * 1024
    private const val PREFETCH_BYTES = 8L * 1024 * 1024

    @Volatile private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(
            File(context.applicationContext.cacheDir, "audio"),
            LeastRecentlyUsedCacheEvictor(LIMIT),
            StandaloneDatabaseProvider(context.applicationContext),
        ).also { cache = it }
    }

    fun size(context: Context): Long = get(context).cacheSpace

    fun clear(context: Context) {
        val c = get(context)
        c.keys.toList().forEach { runCatching { c.removeResource(it) } }
    }

    /** 站内音频地址带登录令牌，令牌会变；缓存键去掉它，换了令牌也能命中。 */
    private val keys = CacheKeyFactory { spec ->
        val uri = spec.uri
        val builder = uri.buildUpon().clearQuery()
        uri.queryParameterNames.filter { it != "token" }.forEach { name ->
            uri.getQueryParameters(name).forEach { builder.appendQueryParameter(name, it) }
        }
        builder.build().toString()
    }

    /** japaneseasmr 的音频域名没有来源页就返回 403，只给它们加，别的站不受影响。 */
    private fun withReferer(upstream: DataSource.Factory): DataSource.Factory =
        androidx.media3.datasource.ResolvingDataSource.Factory(upstream) { spec ->
            if (com.nlhaiuy.asplayer.core.Japanese.isMediaHost(spec.uri.host))
                spec.withAdditionalHeaders(mapOf("Referer" to com.nlhaiuy.asplayer.core.Japanese.REFERER))
            else spec
        }

    private fun cached(context: Context): CacheDataSource.Factory {
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        return CacheDataSource.Factory()
            .setCache(get(context))
            .setCacheKeyFactory(keys)
            .setUpstreamDataSourceFactory(withReferer(DefaultDataSource.Factory(context, http)))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /** 网络地址走缓存，本地文件直接读，不占缓存空间。 */
    fun factory(context: Context): DataSource.Factory {
        val remote = cached(context)
        val app = context.applicationContext
        return DataSource.Factory { Routing(DefaultDataSource.Factory(app).createDataSource(), remote.createDataSource()) }
    }

    /** 把一个地址开头的一段（约 8 MB）下载进缓存。run() 会阻塞，cancel() 可以从别的线程中断。 */
    class Prefetch(context: Context, uri: String) {
        private val writer = CacheWriter(
            cached(context).createDataSource(),
            DataSpec.Builder().setUri(Uri.parse(uri)).setLength(PREFETCH_BYTES).build(),
            null,
            null,
        )

        fun run() = writer.cache()
        fun cancel() = writer.cancel()
    }

    private class Routing(private val local: DataSource, private val remote: DataSource) : DataSource {
        private var active: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) {
            local.addTransferListener(transferListener)
            remote.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val scheme = dataSpec.uri.scheme
            val target = if (scheme == "http" || scheme == "https") remote else local
            active = target
            return target.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = active!!.read(buffer, offset, length)

        override fun getUri(): Uri? = active?.uri

        override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders ?: emptyMap()

        override fun close() {
            try {
                active?.close()
            } finally {
                active = null
            }
        }
    }
}
