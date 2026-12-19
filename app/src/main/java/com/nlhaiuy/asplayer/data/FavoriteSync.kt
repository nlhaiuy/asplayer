package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.Favorite
import com.nlhaiuy.asplayer.core.FavoriteCodec
import com.nlhaiuy.asplayer.core.Rules
import com.nlhaiuy.asplayer.core.SyncEntry
import com.nlhaiuy.asplayer.core.favoritesOf
import com.nlhaiuy.asplayer.core.rulesOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * OR-Set 多设备同步：标签/社团/声优收藏、黑白名单词条、系列收藏都是集合条目，
 * 每条带毫秒时间戳，删除留墓碑。同步时本地与云端逐条合并（同键取最新、并发添加胜），
 * 两台设备同时改不同条目互不覆盖，删除靠墓碑传播不复活。
 * 云端仍是私享播放列表描述分片（v3 带整组校验，分片新旧混合时整次作废重试）。
 * 本地条目状态存 [Store.syncEntries]；界面数据仍以收藏/规则本身为真源，
 * 本地改动时先把快照与条目状态对账（新增打时间戳、消失变墓碑），再合并上传。
 */
class FavoriteSync(
    private val client: OnlineClient,
    private val store: Store,
    private val scope: CoroutineScope,
    private val read: () -> List<Favorite>,
    private val readRules: () -> Rules,
    private val replace: (List<Favorite>, Rules?) -> Unit,
) {
    private val lock = Mutex()
    private var pushJob: Job? = null

    private fun now() = System.currentTimeMillis()

    private fun loadEntries(): List<SyncEntry> =
        runCatching { AppJson.decodeFromString<List<SyncEntry>>(store.syncEntries) }.getOrDefault(emptyList())

    private fun saveEntries(entries: List<SyncEntry>) {
        store.syncEntries = AppJson.encodeToString(entries)
    }

    /**
     * 本地快照与条目状态对账：快照里有、条目里没有（或已墓碑）的打当前时间戳复活/新增；
     * 条目存活但快照里没了的变墓碑。首次迁移（条目为空）用上次同步时间，避免把旧收藏
     * 当成刚添加而压过其他设备的删除。
     */
    private fun reconcileLocal(): List<SyncEntry> {
        val stored = loadEntries()
        val snapshot = SyncEntry.fromSnapshot(read(), readRules(), 0L).associateBy { it.key }
        val first = stored.isEmpty()
        val stamp = if (first && store.favoritesAt > 0) store.favoritesAt * 1000 else now()
        val map = stored.associateBy { it.key }.toMutableMap()
        snapshot.values.forEach { s ->
            val old = map[s.key]
            if (old == null || old.removed || old.value != s.value) {
                map[s.key] = s.copy(at = if (old == null && first) stamp else now())
            }
        }
        map.values.toList().forEach { e ->
            if (!e.removed && e.key !in snapshot) map[e.key] = e.copy(at = now(), removed = true)
        }
        val result = map.values.sortedBy { it.key }
        saveEntries(result)
        return result
    }

    /** 登录后、启动时调用；失败保持原状，下次再试。 */
    suspend fun sync(account: String) = lock.withLock {
        val shards = withContext(Dispatchers.IO) { client.syncShards() }
        // 校验失败抛异常：整次作废，本地不动
        val remote = FavoriteCodec.decodeEntries(shards.map { it.description })
        val local = reconcileLocal()
        val linked = store.favoritesOwner == account
        val merged = when {
            remote == null -> local
            !linked -> SyncEntry.merge(local, remote)
            else -> SyncEntry.merge(local, remote)
        }
        saveEntries(merged)
        apply(merged)
        if (remote == null || merged != remote.sortedBy { it.key }) {
            push(account, merged, shards.map { it.id })
        } else {
            finish(account)
        }
    }

    /** 本地有改动：对账打戳，停 0.9 秒再同步上传，连续点几下只传一次。 */
    fun changed(account: String?) {
        reconcileLocal()
        store.favoritesAt = now() / 1000
        store.favoritesDirty = true
        if (account == null) return
        pushJob?.cancel()
        pushJob = scope.launch {
            delay(900)
            runCatching { sync(account) }
        }
    }

    suspend fun flush(account: String) {
        if (store.favoritesDirty) sync(account)
    }

    private suspend fun apply(entries: List<SyncEntry>) {
        withContext(Dispatchers.Main.immediate) {
            replace(favoritesOf(entries), rulesOf(entries))
        }
    }

    private suspend fun push(account: String, entries: List<SyncEntry>, existing: List<String>) {
        val shards = FavoriteCodec.encodeEntries(entries, now())
        withContext(Dispatchers.IO) {
            val current = client.syncShards().associateBy { it.id }
            shards.forEachIndexed { i, text ->
                val id = existing.getOrNull(i)
                if (id == null) client.createPlaylist(FavoriteCodec.shardName(i), text, 0)
                else if (current[id]?.description != text) client.editPlaylist(id, FavoriteCodec.shardName(i), text, 0)
            }
            existing.drop(shards.size).forEach { runCatching { client.deletePlaylist(it) } }
        }
        finish(account)
    }

    private fun finish(account: String) {
        store.favoritesOwner = account
        store.favoritesAt = now() / 1000
        store.favoritesDirty = false
    }
}
