package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.core.Favorite
import com.nlhaiuy.asplayer.core.FavoriteCodec
import com.nlhaiuy.asplayer.core.Rules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 把本地收藏（含黑白名单、系列收藏）和云端的私享分片列表对齐。本地始终是界面读取的唯一数据源，云端只在登录、启动和改动后同步。
 *
 * - 云端没有数据：本地有就整体上传。
 * - 这个账号第一次同步：云端与本地取并集，避免丢收藏。
 * - 之后：本地有未上传的改动且更新时间不早于云端就上传，否则采用云端。
 */
class FavoriteSync(
    private val client: OnlineClient,
    private val store: Store,
    private val scope: CoroutineScope,
    private val read: () -> List<Favorite>,
    /** 黑白名单和系列收藏跟标签收藏放在同一组分片里，一起同步。 */
    private val readRules: () -> Rules,
    /** [Rules] 为 null 表示云端数据是旧版写的、不带规则，本地规则保持不动。 */
    private val replace: (List<Favorite>, Rules?) -> Unit,
) {
    private val lock = Mutex()
    private var pushJob: Job? = null

    private fun now() = System.currentTimeMillis() / 1000

    /** 登录后、启动时调用；失败时保持原状，下次再试。 */
    suspend fun sync(account: String) = lock.withLock {
        val shards = withContext(Dispatchers.IO) { client.syncShards() }
        val remote = FavoriteCodec.decode(shards.map { it.description })
        val local = read()
        val localRules = readRules()
        val linked = store.favoritesOwner == account
        when {
            remote == null -> {
                if (local.isNotEmpty() || localRules != Rules()) push(account, local, localRules, store.favoritesAt.takeIf { it > 0 } ?: now(), shards.map { it.id })
                else finish(account, store.favoritesAt)
            }
            !linked -> {
                val have = remote.favorites.map { it.key }.toSet()
                val extra = local.filter { it.id.isNotBlank() && it.key !in have }
                val merged = remote.favorites + extra
                val mergedRules = remote.rules?.union(localRules) ?: localRules
                apply(account, merged, mergedRules, remote.updatedAt)
                if (extra.isNotEmpty() || mergedRules != remote.rules) push(account, merged, mergedRules, now(), shards.map { it.id })
            }
            store.favoritesDirty && store.favoritesAt >= remote.updatedAt -> push(account, local, localRules, store.favoritesAt, shards.map { it.id })
            else -> apply(account, remote.favorites, remote.rules, remote.updatedAt)
        }
    }

    /** 收藏有改动：记下时间，停 0.9 秒再上传，连续点几下只传一次。 */
    fun changed(account: String?) {
        store.favoritesAt = now()
        store.favoritesDirty = true
        if (account == null) return
        pushJob?.cancel()
        pushJob = scope.launch {
            delay(900)
            runCatching { flush(account) }
        }
    }

    suspend fun flush(account: String) = lock.withLock {
        if (!store.favoritesDirty) return@withLock
        val ids = withContext(Dispatchers.IO) { client.syncShards() }.map { it.id }
        push(account, read(), readRules(), store.favoritesAt, ids)
    }

    private suspend fun push(account: String, list: List<Favorite>, rules: Rules, at: Long, existing: List<String>) {
        val shards = FavoriteCodec.encode(list, rules, at)
        withContext(Dispatchers.IO) {
            val current = client.syncShards().associateBy { it.id }
            shards.forEachIndexed { i, text ->
                val id = existing.getOrNull(i)
                if (id == null) client.createPlaylist(FavoriteCodec.shardName(i), text, 0)
                else if (current[id]?.description != text) client.editPlaylist(id, FavoriteCodec.shardName(i), text, 0)
            }
            existing.drop(shards.size).forEach { runCatching { client.deletePlaylist(it) } }
        }
        // 上传途中又改了收藏的话，保持“未上传”，让后面排队的那次再传
        finish(account, at, clearDirty = store.favoritesAt == at)
    }

    private suspend fun apply(account: String, list: List<Favorite>, rules: Rules?, at: Long) {
        // 先记账再换列表：换列表时补全编号可能马上产生新的改动，它要在记账之后标成“未上传”
        finish(account, at)
        withContext(Dispatchers.Main.immediate) { replace(list, rules) }
    }

    private fun finish(account: String, at: Long, clearDirty: Boolean = true) {
        store.favoritesOwner = account
        store.favoritesAt = at
        if (clearDirty) store.favoritesDirty = false
    }
}
