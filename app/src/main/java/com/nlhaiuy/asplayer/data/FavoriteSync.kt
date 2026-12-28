package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.core.AccountScope
import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.Favorite
import com.nlhaiuy.asplayer.core.FavoriteCodec
import com.nlhaiuy.asplayer.core.HybridClock
import com.nlhaiuy.asplayer.core.OnlinePlaylist
import com.nlhaiuy.asplayer.core.Rules
import com.nlhaiuy.asplayer.core.SyncEntry
import com.nlhaiuy.asplayer.core.favoritesOf
import com.nlhaiuy.asplayer.core.rulesOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import com.nlhaiuy.asplayer.R

/**
 * 同步本地条目准备判定（纯逻辑，审计 13）：账号隔离的核心分支。
 * 已有桶且界面属于该账号（或未登录改动源自该账号）才与快照对账；
 * 界面是别的账号的只用桶本身，绝不串。无桶时旧单桶/未登录桶
 * 归属明确才迁移；换账号的新账号从空桶开始。
 */
internal enum class SyncPrepare {
    RECONCILE_EXISTING, USE_EXISTING, RECONCILE_LEGACY,
    RECONCILE_LOCAL, RECONCILE_EMPTY, EMPTY_NEW,
}

internal fun syncPrepareDecision(
    existing: Boolean,
    localBelongs: Boolean,
    ownerIsKey: Boolean,
    ownerNull: Boolean,
    legacyBelongs: Boolean,
    localBaseNull: Boolean,
): SyncPrepare = when {
    existing && (ownerIsKey || (ownerNull && localBelongs)) -> SyncPrepare.RECONCILE_EXISTING
    existing -> SyncPrepare.USE_EXISTING
    legacyBelongs -> SyncPrepare.RECONCILE_LEGACY
    localBelongs -> SyncPrepare.RECONCILE_LOCAL
    ownerNull && localBaseNull -> SyncPrepare.RECONCILE_EMPTY
    else -> SyncPrepare.EMPTY_NEW
}

/** 同步状态（设置页显示）：上次成功时间、失败原因、是否需要用户确认修复云端分片。 */
data class SyncStatus(
    val syncing: Boolean = false,
    val lastSuccessAt: Long = 0L,
    val lastError: String? = null,
    val needsRepair: Boolean = false,
    val owner: String? = null,
)

/**
 * OR-Set 多设备同步：标签/社团/声优收藏与黑白名单同类词条是集合条目，
 * 每条带混合逻辑时钟时间戳，删除留墓碑（保留 180 天）。同步时本地与云端逐条合并，
 * 两台设备同时改不同条目互不覆盖，删除靠墓碑传播不复活。
 *
 * 云端是 ASMRONE 私享播放列表描述分片 v4（二进制打包、整桶压缩、整组校验、哈希分桶；
 * 旧格式 v2/v3 不读，直接覆盖）。解析不到 id 的词条不建条目、不保留。
 * 拉取失败与云端无数据严格区分；重复/残留分片按校验选组并清理；
 * 校验选不出组时停同步等用户确认修复，未知新版本格式中止不覆盖。
 *
 * 条目内存真源在本类（按账号分桶，未登录桶独立），落盘串行合并一次 edit，
 * 界面快照与条目对账在内存里完成，不读 DataStore 异步落盘的中间态。
 * 账号隔离：换账号不合并上一账号条目；退出清 owner，未登录改动只回源账号。
 */
class FavoriteSync(
    private val context: android.content.Context,
    private val client: OnlineClient,
    private val store: Store,
    private val scope: CoroutineScope,
    /** 当前接口地址：同步桶按「站点地址+账号」分键（审计 37），同名账号跨实例不串桶。 */
    private val host: () -> String,
    /** 当前登录账号：同步入口捕获的账号与它不一致时整轮放弃，不借新令牌推旧桶。 */
    private val currentAccount: () -> String?,
    private val read: () -> List<Favorite>,
    private val readRules: () -> Rules,
    private val replace: (List<Favorite>, Rules?) -> Unit,
) {
    private val lock = Mutex()
    // 落盘串行队列（审计 7）：单线程派发保序，后提交的墓碑状态不会被先提交的旧快照盖掉
    @OptIn(ExperimentalCoroutinesApi::class)
    private val persistDispatcher = Dispatchers.IO.limitedParallelism(1)
    private var pushJob: Job? = null
    private var retryJob: Job? = null
    private var retryAttempt = 0

    // 冷启动治本：sync 文件后台灌入，状态字段延迟初始化——构造时不读
    // 空镜像缓存成真值。所有入口先等 ensureLoaded，灌入完成才读落盘状态。
    private var clock = HybridClock(0L)
    private val buckets = HashMap<String, List<SyncEntry>>()
    // owner/localBase 存账号空间（站点地址+账号）；旧值只有账号名，按当前地址补齐迁移
    private var owner: String? = null
    private var localBase: String? = null
    private var dirty: Boolean = false
    private var lastAttemptAt = System.currentTimeMillis()
    private var activeAccount: String? = null

    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    @Volatile private var stateLoaded = false
    private val stateReady = CompletableDeferred<Unit>()

    init {
        scope.launch { ensureLoaded() }
    }

    /** 等 sync 灌入+播种完成，整份读入落盘状态（只跑一次）。 */
    private suspend fun ensureLoaded() {
        if (stateLoaded) return
        store.awaitSync()
        synchronized(this) {
            if (stateLoaded) return
            clock = HybridClock(store.syncHlc)
            owner = AccountScope.syncOwnerScope(store.favoritesOwner, host())
            localBase = AccountScope.syncOwnerScope(store.syncLocalBase, host())
            dirty = store.favoritesDirty
            activeAccount = owner?.let { accountOfScope(it) }
            _status.value = SyncStatus(
                lastSuccessAt = store.syncLastSuccessAt,
                lastError = store.syncLastError,
                needsRepair = store.syncNeedsRepair,
                owner = owner?.let { accountOfScope(it) },
            )
            stateLoaded = true
        }
        stateReady.complete(Unit)
    }

    private fun now() = System.currentTimeMillis()

    /** 桶键 = 账号空间（审计 37）；未登录桶同样按站点分开。 */
    private fun bucketKey(account: String?) = AccountScope.syncBucketKey(host(), account)

    private fun accountOfScope(scopeKey: String): String? =
        scopeKey.substringAfter("|a:", "").takeIf { it.isNotEmpty() && it != "-" }

    /**
     * 读桶（内存真源，首次从落盘载入并规范化键）。不存在返回 null。
     * 新空间桶不存在时认领旧键桶（只有账号名，审计 37 迁移，旧数据不丢）。
     */
    @Synchronized
    private fun loadBucket(key: String): List<SyncEntry>? {
        buckets[key]?.let { return it }
        val json = store.syncBucket(key)
            ?: store.claimLegacySyncBucket(
                AccountScope.legacySyncBucketKey(accountOfScope(key)), key,
            )
            ?: return null
        val entries = runCatching { AppJson.decodeFromString<List<SyncEntry>>(json) }
            .getOrDefault(emptyList())
        // 非 id 条目（旧待解析键、系列键等）载入时直接剔除，存储里不留残留
        val normalized = FavoriteCodec.syncable(entries)
        buckets[key] = normalized
        clock.observeAll(normalized)
        return normalized
    }

    /** 旧版单桶迁移源（syncEntries）：只在归属明确时用。 */
    private fun legacyEntries(): List<SyncEntry> =
        runCatching { AppJson.decodeFromString<List<SyncEntry>>(store.syncEntries) }
            .getOrDefault(emptyList())

    @Synchronized
    private fun setBucket(key: String, entries: List<SyncEntry>) {
        buckets[key] = entries
        clock.observeAll(entries)
    }

    /**
     * 串行落盘（审计 7）：单线程队列保序 + 关键写等落盘，
     * 状态同批一次写，提交顺序即执行顺序，墓碑被杀不丢。
     */
    private fun persist(bucketKey: String? = null) {
        val entriesJson = bucketKey?.let { key ->
            synchronized(this) { buckets[key] }?.let { AppJson.encodeToString(it) }
        }
        val snapshot = Triple(dirty, owner, localBase)
        val statusNow = _status.value
        scope.launch(persistDispatcher) {
            runCatching {
                store.saveSyncStateNow(
                    bucketKey = bucketKey,
                    entriesJson = entriesJson,
                    dirty = snapshot.first,
                    owner = snapshot.second,
                    atSec = now() / 1000,
                    hlc = clock.last,
                    lastSuccessAt = statusNow.lastSuccessAt,
                    lastError = statusNow.lastError,
                    needsRepair = statusNow.needsRepair,
                    localBase = snapshot.third,
                )
            }
        }
    }

    /**
     * 界面快照与条目对账：快照里有、条目里没有（或已墓碑）的打新戳复活/新增；
     * 条目存活但快照里没了的变墓碑。首次迁移（条目为空）用上次同步时间，
     * 避免把旧收藏当成刚添加而压过其他设备的删除。
     */
    @Synchronized
    private fun reconcile(
        key: String,
        base: List<SyncEntry>,
        reviveRemoved: Boolean = true,
    ): List<SyncEntry> {
        val snapshot = SyncEntry.fromSnapshot(read(), readRules(), 0L).associateBy { it.key }
        val first = base.isEmpty()
        val firstStamp = if (first && store.favoritesAt > 0) store.favoritesAt * 1000 else 0L
        val map = base.associateBy { it.key }.toMutableMap()
        snapshot.values.forEach { s ->
            val old = map[s.key]
            // sync 桶损坏后以云端为基底对账时，云端墓碑不被本地旧快照复活
            if (!reviveRemoved && old?.removed == true) return@forEach
            if (old == null || old.removed || old.value != s.value) {
                map[s.key] = s.copy(at = if (old == null && first && firstStamp > 0) firstStamp else clock.stamp(now()))
            }
        }
        map.values.toList().forEach { e ->
            if (!e.removed && e.key !in snapshot) {
                map[e.key] = e.copy(at = clock.stamp(now()), removed = true)
            }
        }
        val result = FavoriteCodec.syncable(SyncEntry.gc(map.values.sortedBy { it.key }, now()))
        setBucket(key, result)
        return result
    }

    /**
     * 准备某账号的本地条目，账号隔离核心：
     * - 该账号桶已存在：当前界面属于该账号（或未登录改动源自该账号）才对账快照，
     *   否则界面是别的账号的，只用桶本身，绝不串。
     * - 桶不存在：旧单桶/未登录桶归属明确（owner 相同或从未登录）才迁移；
     *   换账号的新账号从空桶开始，只与它自己的云端合并。
     */
    @Synchronized
    private fun prepareLocal(key: String, reconcileSnapshot: Boolean = true): List<SyncEntry> {
        val existing = loadBucket(key)
        val local = loadBucket(bucketKey(null))
        val localBelongs = local != null && (localBase == key || (localBase == null && owner == null))
        val legacy = if (existing == null) legacyEntries() else emptyList()
        val legacyBelongs = legacy.isNotEmpty() && (owner == key || owner == null)
        return when (syncPrepareDecision(
            existing = existing != null,
            localBelongs = localBelongs,
            ownerIsKey = owner == key,
            ownerNull = owner == null,
            legacyBelongs = legacyBelongs,
            localBaseNull = localBase == null,
        )) {
            SyncPrepare.RECONCILE_EXISTING, SyncPrepare.USE_EXISTING -> {
                var base = existing!!
                if (localBelongs && owner == null) base = SyncEntry.merge(base, local!!)
                if (reconcileSnapshot && (owner == key || (owner == null && localBelongs))) {
                    reconcile(key, base)
                } else base.also { setBucket(key, it) }
            }
            // 快照/桶失效时不对账：只用条目本身与云端合并恢复，绝不打墓碑
            SyncPrepare.RECONCILE_LEGACY -> {
                val base = SyncEntry.merge(legacy, if (localBelongs) local!! else emptyList())
                if (reconcileSnapshot) reconcile(key, base) else base.also { setBucket(key, it) }
            }
            SyncPrepare.RECONCILE_LOCAL ->
                if (reconcileSnapshot) reconcile(key, local!!)
                else local!!.also { setBucket(key, it) }
            SyncPrepare.RECONCILE_EMPTY ->
                if (reconcileSnapshot) reconcile(key, emptyList())
                else emptyList<SyncEntry>().also { setBucket(key, it) }
            SyncPrepare.EMPTY_NEW -> emptyList<SyncEntry>().also { setBucket(key, it) }
        }
    }

    /** 登录后、启动、手动同步。失败记状态并退避重试，不吞错。 */
    suspend fun sync(account: String) {
        ensureLoaded()
        // 等灌入期间可能已退出/换账号：捕获的账号不是当前账号就放弃本轮
        if (currentAccount() != account) return
        lock.withLock { syncLocked(account, repair = false) }
    }

    /** 用户确认修复：云端分片校验选不出组时，以本地整组覆盖云端。 */
    suspend fun repair(account: String) {
        ensureLoaded()
        if (currentAccount() != account) return
        lock.withLock { syncLocked(account, repair = true) }
    }

    private suspend fun syncLocked(account: String, repair: Boolean) {
        // 本轮同步绑定的桶键在开始时捕获；账号/地址中途变了整轮放弃，
        // 绝不借新账号令牌把旧桶推到新账号云端（推送前再校验一次）
        val startHost = host()
        val key = bucketKey(account)
        // 主库/sync 损坏：快照或桶是假空，禁止对账打墓碑、禁止修复覆盖云端；
        // 只以条目+云端合并恢复快照，成功后清失效标记
        val invalid = store.snapshotInvalid || store.syncStateInvalid
        activeAccount = account
        lastAttemptAt = now()
        _status.value = _status.value.copy(syncing = true, owner = account)
        try {
            if (repair && invalid) {
                throw IllegalStateException(context.getString(R.string.favorite_sync_invalid))
            }
            val shards = withContext(Dispatchers.IO) { client.syncShards() }
            if (currentAccount() != account || host() != startHost) {
                _status.value = _status.value.copy(syncing = false)
                return
            }
            val merged: List<SyncEntry>
            val selection: FavoriteCodec.Selection?
            if (repair) {
                selection = null
                merged = SyncEntry.gc(prepareLocal(key), now())
            } else {
                // 拉取失败在 syncShards 已抛错；这里选组失败（混合/缺头/未知版本）整次中止
                selection = FavoriteCodec.selectShards(
                    shards.map { FavoriteCodec.shardIndex(it.name)!! to it.description }
                )
                val remote = FavoriteCodec.decodeEntries(selection.descriptions)
                remote?.let { clock.observeAll(it) }
                val local = when {
                    // 快照假空：不对账，只用桶+云端恢复快照，绝不打墓碑
                    store.snapshotInvalid -> prepareLocal(key, reconcileSnapshot = false)
                    // 桶假空、快照是真：以云端条目为基底对账快照，
                    // 云端墓碑不复活，快照独有条目补进桶，不抹快照
                    store.syncStateInvalid -> reconcile(key, remote.orEmpty(), reviveRemoved = false)
                    else -> prepareLocal(key)
                }
                merged = SyncEntry.gc(SyncEntry.merge(local, remote.orEmpty()), now())
                val remoteNormalized = remote?.let { SyncEntry.merge(it, emptyList()) }
                if (remote != null && FavoriteCodec.syncable(merged) == remoteNormalized && selection.extraCount == 0) {
                    setBucket(key, merged)
                    apply(merged)
                    if (invalid) store.clearSyncInvalid()
                    finish(key, account)
                    return
                }
            }
            if (currentAccount() != account || host() != startHost) {
                _status.value = _status.value.copy(syncing = false)
                return
            }
            setBucket(key, merged)
            apply(merged)
            dirty = true
            push(account, merged, shards, selection)
            if (invalid) store.clearSyncInvalid()
            finish(key, account)
        } catch (e: CancellationException) {
            _status.value = _status.value.copy(syncing = false)
            throw e
        } catch (e: Exception) {
            val unknown = e is FavoriteCodec.UnknownSyncVersionException
            _status.value = _status.value.copy(
                syncing = false,
                lastError = when {
                    unknown -> context.getString(R.string.favorite_sync_unknown_1)
                    e.message?.startsWith("sync shards") == true ->
                        context.getString(R.string.favorite_sync_unknown_2)
                    else -> e.message ?: context.getString(R.string.favorite_sync_unknown_3)
                },
                needsRepair = !unknown && e.message?.startsWith("sync shards") == true,
            )
            persist(key)
            if (!unknown) scheduleRetry(account)
            throw e
        }
    }

    private fun finish(key: String, account: String) {
        owner = key
        dirty = false
        retryAttempt = 0
        retryJob?.cancel()
        _status.value = SyncStatus(
            syncing = false,
            lastSuccessAt = now(),
            lastError = null,
            needsRepair = false,
            owner = account,
        )
        persist(key)
    }

    /** 失败退避重试：30 秒、2 分钟、10 分钟，之后停（回前台/手动再触发）。 */
    private fun scheduleRetry(account: String) {
        val delays = longArrayOf(30_000, 120_000, 600_000)
        if (retryAttempt >= delays.size) return
        val wait = delays[retryAttempt++]
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(wait)
            if (activeAccount == account) runCatching { sync(account) }
        }
    }

    /**
     * 推送整组分片：复用本次已拉到的分片（不二次拉列表），同序号重复/残留尾片一并删除，
     * 删片失败不吞。写完回读校验，读回的条目与要推的不一致即报错重试。
     */
    private suspend fun push(
        account: String,
        entries: List<SyncEntry>,
        existing: List<OnlinePlaylist>,
        selection: FavoriteCodec.Selection?,
    ) {
        val texts = FavoriteCodec.encodeEntries(entries, now())
        withContext(Dispatchers.IO) {
            // 每序号保留一个分片复用：优先选组里校验通过的那个，其余删除
            val byIndex = existing.groupBy { FavoriteCodec.shardIndex(it.name)!! }
            val keep = HashMap<Int, OnlinePlaylist>()
            byIndex.forEach { (index, list) ->
                val chosen = selection?.descriptions?.getOrNull(index)
                keep[index] = list.firstOrNull { it.description.trim() == chosen } ?: list.first()
            }
            texts.forEachIndexed { i, text ->
                val shard = keep[i]
                if (shard == null) client.createPlaylist(FavoriteCodec.shardName(i), text, 0)
                else if (shard.description != text) {
                    client.editPlaylist(shard.id, FavoriteCodec.shardName(i), text, 0)
                }
            }
            val keepIds = texts.indices.mapNotNull { keep[it]?.id }.toSet()
            existing.filter { it.id !in keepIds }.forEach { client.deletePlaylist(it.id) }
            // 回读校验：整组能选出、解码条目与推送一致，才算成功
            val back = client.syncShards()
            val backSelection = FavoriteCodec.selectShards(
                back.map { FavoriteCodec.shardIndex(it.name)!! to it.description }
            )
            val backEntries = FavoriteCodec.decodeEntries(backSelection.descriptions)
                ?.let { SyncEntry.merge(it, emptyList()) }
            if (backEntries != FavoriteCodec.syncable(entries) || backSelection.extraCount > 0) {
                throw IllegalStateException("sync readback mismatch")
            }
        }
    }

    /** 本地有改动：对账打戳，停 0.9 秒再同步上传，连续点几下只传一次。未登录只进未登录桶。 */
    fun changed(account: String?) {
        if (!stateLoaded) {
            // 灌入完成后再对账：快照届时读，改动不丢
            scope.launch { ensureLoaded(); changed(account) }
            return
        }
        // 等灌入期间账号已变：捕获的改动不记到新账号头上
        if (currentAccount() != account) return
        val key = bucketKey(account)
        // 快照/桶失效：禁止对账打墓碑，只标记待同步，联网同步从云端恢复
        if (store.snapshotInvalid || store.syncStateInvalid) {
            dirty = true
            persist()
            if (account != null) {
                pushJob?.cancel()
                pushJob = scope.launch {
                    delay(900)
                    runCatching { sync(account) }
                }
            }
            return
        }
        // 换账号后首次同步还没成功时界面仍是上一账号的：不对账快照，只标记待同步，
        // 免得把上一账号收藏写进新账号桶。同步成功后界面即新账号数据，再改动才对账。
        if (account != null && loadBucket(key) == null && owner != null && owner != key) {
            dirty = true
            persist()
            pushJob?.cancel()
            pushJob = scope.launch {
                delay(900)
                runCatching { sync(account) }
            }
            return
        }
        if (account == null && loadBucket(key) == null && owner != null) localBase = owner
        val base = loadBucket(key) ?: if (account == null) emptyList() else prepareLocal(key)
        reconcile(key, base)
        dirty = true
        persist(key)
        if (account == null) return
        pushJob?.cancel()
        pushJob = scope.launch {
            delay(900)
            runCatching { sync(account) }
        }
    }

    /** 回前台/网络恢复：有未推改动立刻同步；否则距上次尝试超 5 分钟才拉取。 */
    fun foreground(account: String) {
        scope.launch {
            ensureLoaded()
            if (currentAccount() != account) return@launch
            if (!dirty && now() - lastAttemptAt < FOREGROUND_INTERVAL_MS) return@launch
            runCatching { sync(account) }
        }
    }

    suspend fun flush(account: String) {
        ensureLoaded()
        if (dirty) sync(account)
    }

    /** 退出登录：当前快照进未登录桶（标明源账号空间），清 owner；改动只回该空间。 */
    fun onLogout(account: String?) {
        if (!stateLoaded) {
            scope.launch { ensureLoaded(); onLogout(account) }
            return
        }
        val localKey = bucketKey(null)
        val local = loadBucket(localKey).orEmpty()
        // 快照失效时不对账：假空快照会把未登录桶全打墓碑
        if (!store.snapshotInvalid && !store.syncStateInvalid) reconcile(localKey, local)
        localBase = account?.let { bucketKey(it) }
        owner = null
        activeAccount = null
        retryJob?.cancel()
        _status.value = _status.value.copy(owner = null)
        persist(localKey)
    }

    private suspend fun apply(entries: List<SyncEntry>) {
        // 规则顺序保持本地原样：previous 传当前文本，新增词条追加
        val rules = rulesOf(entries, readRules())
        withContext(Dispatchers.Main.immediate) {
            replace(favoritesOf(entries), rules)
        }
    }

    companion object {
        private const val FOREGROUND_INTERVAL_MS = 5 * 60 * 1000L
    }
}
