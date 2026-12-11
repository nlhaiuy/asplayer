package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.core.Rules
import com.nlhaiuy.asplayer.core.RulesCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 黑白名单和系列收藏的云端同步，规则与 [FavoriteSync] 一致：本地是界面读取的唯一数据源。
 *
 * - 云端没有数据：本地有就整体上传。
 * - 这个账号第一次同步：云端与本地取并集再上传，避免丢规则。
 * - 之后：本地有未上传的改动且更新时间不早于云端就上传，否则采用云端。
 */
class RulesSync(
    private val store: Store,
    private val scope: CoroutineScope,
    private val read: () -> Rules,
    private val replace: (Rules) -> Unit,
) {
    private val lock = Mutex()
    private var pushJob: Job? = null

    private fun now() = System.currentTimeMillis() / 1000

    suspend fun sync(account: String) = lock.withLock {
        val shards = withContext(Dispatchers.IO) { OnlineClient.rulesShards() }
        val remote = RulesCodec.decode(shards.map { it.description })
        val local = read()
        val ids = shards.map { it.id }
        when {
            remote == null -> {
                if (local != Rules()) push(account, local, store.rulesAt.takeIf { it > 0 } ?: now(), ids)
                else finish(account, store.rulesAt)
            }
            store.rulesOwner != account -> {
                val merged = remote.rules.union(local)
                apply(account, merged, remote.updatedAt)
                if (merged != remote.rules) push(account, merged, now(), ids)
            }
            store.rulesDirty && store.rulesAt >= remote.updatedAt -> push(account, local, store.rulesAt, ids)
            else -> apply(account, remote.rules, remote.updatedAt)
        }
    }

    /** 规则有改动：记下时间，停 0.9 秒再上传。 */
    fun changed(account: String?) {
        store.rulesAt = now()
        store.rulesDirty = true
        if (account == null) return
        pushJob?.cancel()
        pushJob = scope.launch {
            delay(900)
            runCatching { flush(account) }
        }
    }

    suspend fun flush(account: String) = lock.withLock {
        if (!store.rulesDirty) return@withLock
        val ids = withContext(Dispatchers.IO) { OnlineClient.rulesShards() }.map { it.id }
        push(account, read(), store.rulesAt, ids)
    }

    private suspend fun push(account: String, rules: Rules, at: Long, existing: List<String>) {
        val shards = RulesCodec.encode(rules, at)
        withContext(Dispatchers.IO) {
            val current = OnlineClient.rulesShards().associateBy { it.id }
            shards.forEachIndexed { i, text ->
                val id = existing.getOrNull(i)
                if (id == null) OnlineClient.createPlaylist(RulesCodec.shardName(i), text, 0)
                else if (current[id]?.description != text) OnlineClient.editPlaylist(id, RulesCodec.shardName(i), text, 0)
            }
            existing.drop(shards.size).forEach { runCatching { OnlineClient.deletePlaylist(it) } }
        }
        finish(account, at, clearDirty = store.rulesAt == at)
    }

    private suspend fun apply(account: String, rules: Rules, at: Long) {
        finish(account, at)
        withContext(Dispatchers.Main.immediate) { replace(rules) }
    }

    private fun finish(account: String, at: Long, clearDirty: Boolean = true) {
        store.rulesOwner = account
        store.rulesAt = at
        if (clearDirty) store.rulesDirty = false
    }
}
