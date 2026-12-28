package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.core.AccountScope
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.nlhaiuy.asplayer.core.DspSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.SearchSyntax
import com.nlhaiuy.asplayer.R

/** 悬浮歌词设置；y 为 -1 表示使用默认位置。 */
data class FloatingConfig(
    val enabled: Boolean = false,
    val locked: Boolean = false,
    val textSize: Int = 18,
    val color: Int = 0,
    val y: Int = -1,
    /** 不透明度百分比，100 为完全不透明。 */
    val alpha: Int = 100,
)

enum class ThemeMode(@androidx.annotation.StringRes val labelRes: Int) { SYSTEM(R.string.store_label_1), LIGHT(R.string.store_label_2), DARK(R.string.store_label_3) }

/** 全局主题色来源：壁纸动态色 / 固定种子色 / 当前播放封面取色。 */
enum class GlobalThemeSource(@androidx.annotation.StringRes val labelRes: Int) {
    WALLPAPER(R.string.theme_global_wallpaper),
    SEED(R.string.theme_global_seed),
    COVER(R.string.theme_global_cover),
}

/** 播放器（播放页+迷你栏）主题色来源，独立于全局：跟随全局或始终封面取色。 */
enum class PlayerThemeSource(@androidx.annotation.StringRes val labelRes: Int) {
    FOLLOW_GLOBAL(R.string.theme_player_follow),
    COVER(R.string.theme_player_cover),
}

/**
 * 种子色板定案 Radix Colors step 9 十四色（2026-12-26 林原选定）。
 * 色值出处与许可证见 THIRD_PARTY_NOTICES.md；设置页色圆与旧存档迁移共用此表。
 */
internal val RADIX_SEED_COLORS: List<Int> = listOf(
    0xFFE54D2E.toInt(), 0xFFE5484D.toInt(), 0xFFE93D82.toInt(), 0xFFD6409F.toInt(),
    0xFF8E4EC6.toInt(), 0xFF6E56CF.toInt(), 0xFF5B5BD6.toInt(), 0xFF3E63DD.toInt(),
    0xFF0090FF.toInt(), 0xFF00A2C7.toInt(), 0xFF12A594.toInt(), 0xFF30A46C.toInt(),
    0xFFF76B15.toInt(), 0xFFFFC53D.toInt(),
)

/**
 * 旧存档种子迁移：不在 Radix 集内的旧色（Material 八色、500 档、
 * Tailwind/Catppuccin 测试值）按 RGB 距离映射到最接近的 Radix 色，
 * 选中态与实际主题色保持一致；下次写设置时落盘新值。
 */
internal fun migrateSeedColor(argb: Int): Int {
    if (argb in RADIX_SEED_COLORS) return argb
    fun dist(c: Int): Int {
        val dr = ((argb shr 16) and 0xFF) - ((c shr 16) and 0xFF)
        val dg = ((argb shr 8) and 0xFF) - ((c shr 8) and 0xFF)
        val db = (argb and 0xFF) - (c and 0xFF)
        return dr * dr + dg * dg + db * db
    }
    return RADIX_SEED_COLORS.minByOrNull { dist(it) } ?: RADIX_SEED_COLORS[5]
}

/** 全应用字体大小档位：乘在系统 fontScale 之上，经 LocalDensity 全局生效。 */
enum class FontScale(@androidx.annotation.StringRes val labelRes: Int, val factor: Float) {
    SMALL(R.string.store_factor_1, 0.9f), STANDARD(R.string.store_factor_2, 1.0f), LARGE(R.string.store_factor_3, 1.15f)
}

data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val fontScale: FontScale = FontScale.STANDARD,
    val hiRes: Boolean = true,
    val keepScreenOn: Boolean = false,
    val lyricSize: Int = 22,
    val infoLocale: String = "zh_CN",
    /** 没有连接耳机（外放）时不播放，并提示。 */
    val pauseOnSpeaker: Boolean = true,
    /** 屏蔽关键词，语法与搜索相同；命中的作品不出现在在线搜索结果里。 */
    val blockWords: String = "",
    /** 白名单：命中的作品不受黑名单影响。语法同上。 */
    val allowWords: String = "",
    /** 预加载下一首：提前缓冲，并在非流量计费网络下把整首下载进缓存。 */
    val preloadNext: Boolean = true,
    /** 调试日志开关（诊断用，默认关）：开启后关键路径写文件。 */
    val debugLog: Boolean = false,
    /** 进度条右端显示总时长（true）还是剩余时间（false），Sona 同为持久化设置。 */
    val showsTotalDuration: Boolean = false,
    /** 全局主题色来源（默认封面取色，等价旧版封面取色开）。 */
    val globalTheme: GlobalThemeSource = GlobalThemeSource.COVER,
    /** 固定种子色 ARGB（全局主题选种子色时生效）。 */
    val seedColor: Int = 0xFF6E56CF.toInt(), // Radix Violet
    /** 播放器主题色来源（默认跟随全局，等价旧版行为）。 */
    val playerTheme: PlayerThemeSource = PlayerThemeSource.FOLLOW_GLOBAL,
    /** 在线字幕源（默认开）：关=不刷新索引/不下载/徽标筛选不计在线/播放不取在线，已缓存保留。 */
    val onlineSubtitles: Boolean = true,
)


/**
 * 损坏备份定位用：DataStore 委托的 corruptionHandler 拿不到 Context，
 * Store 构造时先把 applicationContext 放这里，handler 据此找到原文件。
 */
private object StoreContextHolder {
    @Volatile var app: Context? = null

    /** 本进程发生过损坏替换的文件名：读失败与真空分开，同步据此禁止对账。 */
    val corrupted: MutableSet<String> =
        java.util.Collections.synchronizedSet(mutableSetOf())
}

/**
 * DataStore 损坏处理（审计 8）：清空前先把损坏文件原样备份到同目录
 * `<name>.corrupt-<时刻>.bak`（保留最近 3 份），不无声整表丢弃；
 * 同步桶只存独立 sync 文件（见 Store.saveSyncState）；主库或 sync 文件
 * 损坏时置跨文件失效标记，同步禁止拿空快照对账（见 Store.snapshotInvalid）。
 */
private fun corruptionHandler(name: String) = ReplaceFileCorruptionHandler<Preferences> {
    StoreContextHolder.corrupted += name
    runCatching {
        val dir = StoreContextHolder.app?.let { File(it.filesDir, "datastore") }
        val file = dir?.let { File(it, "$name.preferences_pb") }
        if (dir != null && file != null && file.isFile) {
            val backup = File(dir, "$name.corrupt-${System.currentTimeMillis()}.bak")
            file.copyTo(backup, overwrite = true)
            dir.listFiles { f -> f.name.startsWith("$name.corrupt-") && f.name.endsWith(".bak") }
                ?.sortedByDescending { it.name }?.drop(3)?.forEach { it.delete() }
            DebugLog.log("store") { "DataStore $name 损坏，原文件已备份为 ${backup.name}" }
        }
    }
    emptyPreferences()
}

private val Context.asplayerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "asplayer",
    produceMigrations = { listOf(SharedPreferencesMigration(it, "asplayer")) },
    corruptionHandler = corruptionHandler("asplayer"),
)
/** 账号令牌与用户名专用文件（审计 21）：备份规则只排除这一个文件，设置/历史的换机迁移不受影响。 */
private val Context.secretsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "secrets",
    corruptionHandler = corruptionHandler("secrets"),
)
/** 同步桶专用文件（审计 8）：与主库分离，主库损坏时同步状态不跟着清。 */
private val Context.syncDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sync",
    corruptionHandler = corruptionHandler("sync"),
)

/**
 * Preferences DataStore 的状态持有者：数据以 [StateFlow] 暴露（官方推荐的读法），
 * 写走 DataStore.edit 异步落盘。旧版 SharedPreferences 数据由 SharedPreferencesMigration 自动搬过来。
 * 同步 getter 读内存镜像当前值，供非协程调用方使用；镜像在 [Store.ready] 之前
 * 只是默认值，启动期消费者必须等 ready（见 Store 注释，审计 16）。
 */
/**
 * 一个 Preferences DataStore 的串行写队列与内存镜像（审计 7）。
 *
 * 写保序：所有 edit 先进同一条 FIFO 队列，由单个消费者协程逐个落盘，
 * 提交顺序即落盘顺序，同键连续写不会旧盖新（旧实现 IO 多线程池 launch
 * 顺序不保证）。[editNow] 是关键写的 suspend 版：等真正落盘才返回，
 * 调用方在自己的协程里等待，不阻塞主线程；队列消费者永不等待调用方，
 * transform 是普通函数不能反过来等 editNow，无死锁环。
 *
 * 读一致：edit 提交时先把 transform 作用到内存镜像（乐观更新），
 * 写后立刻读到的就是新值（如手动字幕选完马上 loadSubtitle）；
 * 落盘确认追上后以 DataStore 返回值为准对齐。transform 因此会被
 * 执行两次（内存一次、落盘一次），必须是纯函数（只改传入的
 * MutablePreferences），本文件内所有 transform 均满足。
 *
 * 冷启动（审计 16）：构造不再主线程 runBlocking 等磁盘，镜像先空（默认值）、
 * IO 线程异步灌入首份磁盘值，[loaded] 标记灌入完成。灌入前的写不作用到
 * 空镜像（那会把其余键的默认值当真值），先排队，灌入后按序套到真值上；
 * editNow 等灌入完成再走关键写。灌入只取首份磁盘值：之后所有写都经本类，
 * 镜像即真源，磁盘流的后续发射只会是自己写的回声，不再回灌以免旧值闪回。
 */
private class Prefs(private val name: String, private val store: DataStore<Preferences>) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var pendingWrites = 0
    private val _state = MutableStateFlow(emptyPreferences())
    val state: StateFlow<Preferences> = _state

    private val _loaded = MutableStateFlow(false)

    /** 首份磁盘值是否已灌入镜像（读失败也算完成：以空值启动，不闪退）。 */
    val loaded: StateFlow<Boolean> = _loaded

    /** 首份磁盘值读失败/损坏替换：镜像的空是假空，不是真空。灌入后有效。 */
    @Volatile var loadFailed: Boolean = false
        private set

    /** 灌入前排队的写，灌入后按提交顺序套到真值上。 */
    private val queuedEdits = ArrayDeque<(MutablePreferences) -> Unit>()

    private class Write(
        val transform: (MutablePreferences) -> Unit,
        val done: CompletableDeferred<Unit>?,
    )

    private val writes = Channel<Write>(Channel.UNLIMITED)

    init {
        // 异步灌入首份磁盘值（IO 线程，不阻塞主线程）；存档损坏/迁移异常时
        // 以空设置启动，不在启动期闪退（清除数据才能进正是这个症状）
        scope.launch {
            val result = runCatching { store.data.first() }
            loadFailed = result.isFailure || name in StoreContextHolder.corrupted
            val disk = result.getOrDefault(emptyPreferences())
            val queued = synchronized(lock) {
                _state.value = disk
                _loaded.value = true
                queuedEdits.toList().also { queuedEdits.clear() }
            }
            queued.forEach { edit(it) }
        }
        scope.launch {
            for (write in writes) {
                val result = runCatching { store.edit(write.transform) }
                synchronized(lock) {
                    pendingWrites--
                    // 全部落盘后以磁盘真值对齐（写失败时也以磁盘为准，不留幻影值）
                    if (pendingWrites == 0) {
                        result.onSuccess { _state.value = it }
                    }
                }
                if (result.isFailure && synchronized(lock) { pendingWrites } == 0) {
                    runCatching { store.data.first() }.onSuccess { disk ->
                        synchronized(lock) { if (pendingWrites == 0) _state.value = disk }
                    }
                }
                write.done?.let { done ->
                    result.fold({ done.complete(Unit) }, { done.completeExceptionally(it) })
                }
            }
        }
    }

    val all: Map<String, Any> get() = state.value.asMap().mapKeys { it.key.name }
    fun contains(key: String): Boolean = state.value.asMap().keys.any { it.name == key }
    // 旧存档里同名键类型可能不同（迁移/历史版本），按类型安全读取，类型不对用默认值不抛 ClassCast
    private fun raw(key: String): Any? = state.value.asMap().entries.firstOrNull { it.key.name == key }?.value
    fun getString(key: String, default: String?): String? = raw(key) as? String ?: default
    fun getInt(key: String, default: Int): Int = (raw(key) as? Number)?.toInt() ?: default
    fun getLong(key: String, default: Long): Long = (raw(key) as? Number)?.toLong() ?: default
    fun getFloat(key: String, default: Float): Float = (raw(key) as? Number)?.toFloat() ?: default
    fun getBoolean(key: String, default: Boolean): Boolean = raw(key) as? Boolean ?: default
    @Suppress("UNCHECKED_CAST")
    fun getStringSet(key: String, default: Set<String>?): Set<String>? =
        (raw(key) as? Set<*>)?.filterIsInstance<String>()?.toSet() ?: default

    /** 排队落盘（保序）；内存镜像同步乐观更新，写后读即新值。灌入前先排队等真值。 */
    fun edit(transform: (MutablePreferences) -> Unit) {
        synchronized(lock) {
            if (!_loaded.value) {
                queuedEdits.addLast(transform)
                return
            }
            val next = _state.value.toMutablePreferences()
            transform(next)
            _state.value = next.toPreferences()
            pendingWrites++
            // 入队与乐观更新同锁：并发提交顺序即落盘顺序，不逆序
            writes.trySend(Write(transform, null))
        }
    }

    /** 关键写：排队保序且等真正落盘才返回（令牌/同步墓碑/手动字幕）。灌入前先等灌入。 */
    suspend fun editNow(transform: (MutablePreferences) -> Unit) {
        if (!_loaded.value) _loaded.first { it }
        val done = CompletableDeferred<Unit>()
        synchronized(lock) {
            val next = _state.value.toMutablePreferences()
            transform(next)
            _state.value = next.toPreferences()
            pendingWrites++
            writes.trySend(Write(transform, done))
        }
        done.await()
    }
}

class Store(context: Context) {
    private val app = context.applicationContext

    init {
        // 损坏备份 handler 靠它定位原文件，须在任何 DataStore 首次读之前
        StoreContextHolder.app = app
    }

    private val prefs = Prefs("asplayer", app.asplayerDataStore)
    private val secrets = Prefs("secrets", app.secretsDataStore)
    private val syncPrefs = Prefs("sync", app.syncDataStore)

    /**
     * 曲目进度/已听/最近播放（冷启动治本）：独立 Room 库逐行读写，
     * 不再是三份整文件解析的 DataStore。旧三份文件不迁移、直接删除
     * （含 .bak/旧 SharedPreferences 残留）；关键数据走账号同步，
     * 这类数据不关键，不为旧数据留任何尾巴。
     */
    val playbackState = PlaybackStateStore(app) {
        PlaybackStateStore.legacyResidualPaths().forEach { path ->
            // shared_prefs 在 filesDir 的上一级（应用数据目录）
            val base = if (path.startsWith("shared_prefs/")) app.filesDir.parentFile else app.filesDir
            if (base != null) File(base, path).delete()
        }
        // 损坏备份残留（旧 corruptionHandler 留下的 .corrupt-*.bak）
        File(app.filesDir, "datastore").listFiles { f ->
            listOf("positions", "finished", "played").any { f.name.startsWith("$it.corrupt-") }
        }?.forEach { it.delete() }
    }

    private fun edit(transform: (MutablePreferences) -> Unit) = prefs.edit(transform)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _ready = MutableStateFlow(false)

    /**
     * 主 prefs 是否已异步灌入（冷启动治本）：启动屏只等这一份——
     * 主题/字号/封面色/队列/设置都在主 prefs，首帧即真值不闪默认值。
     * secrets/sync/播放状态后台灌入，不挡首帧；它们的消费者必须
     * 异步刷新或延迟初始化，绝不把空镜像缓存成真值（见账号/同步仓库）。
     * ready 之前主 prefs 同步 getter 读到的是默认值，界面靠启动屏等
     * ready 后才组合。设置的单一数据源是 SettingsRepository。
     */
    val ready: StateFlow<Boolean> = _ready

    suspend fun awaitReady() {
        if (!_ready.value) _ready.first { it }
    }

    /** secrets 文件灌入完成（账号令牌真值就绪）。 */
    val secretsLoaded: StateFlow<Boolean> = secrets.loaded

    suspend fun awaitSecrets() {
        if (!secrets.loaded.value) secrets.loaded.first { it }
    }

    /** sync 文件灌入且旧同步状态播种完成（同步状态真值就绪）。 */
    private val _syncLoaded = MutableStateFlow(false)
    val syncLoaded: StateFlow<Boolean> = _syncLoaded

    suspend fun awaitSync() {
        if (!_syncLoaded.value) _syncLoaded.first { it }
    }

    init {
        scope.launch {
            prefs.loaded.first { it }
            // 主库残留清理依赖真值，灌入后才跑
            if (prefs.contains("seriesFavorites")) edit { it.remove(stringPreferencesKey("seriesFavorites")) }
            if (prefs.contains("localProgress")) edit { it.remove(stringPreferencesKey("localProgress")) }
            _ready.value = true
        }
        // 同步播种与令牌迁移后台跑：等各自文件灌入，不挡首帧
        scope.launch {
            prefs.loaded.first { it }
            syncPrefs.loaded.first { it }
            // 损坏失效标记跨文件持久：主库坏标记存 sync 文件、sync 坏标记存主库，
            // 被杀重启后仍禁止拿空快照/空桶对账，直到云端恢复完成才清
            if (prefs.loadFailed) syncPrefs.edit {
                it[booleanPreferencesKey("snapshotInvalid")] = true
            }
            if (syncPrefs.loadFailed) prefs.edit {
                it[booleanPreferencesKey("syncStateInvalid")] = true
            }
            seedSyncStoreIfNeeded()
            _syncLoaded.value = true
        }
        scope.launch {
            prefs.loaded.first { it }
            secrets.loaded.first { it }
            migrateLegacySecrets()
        }
    }

    var settings: Settings
        get() {
            val d = Settings()
            // 旧版把“例外”词条混在屏蔽关键词里：第一次读到时拆成黑名单和白名单
            val legacy = prefs.getString("blockWords", d.blockWords) ?: d.blockWords
            val (block, allow) = if (prefs.contains("allowWords")) {
                legacy to (prefs.getString("allowWords", "") ?: "")
            } else {
                SearchSyntax.splitLegacy(legacy)
            }
            return Settings(
                theme = ThemeMode.entries.getOrElse(prefs.getInt("theme", 0).coerceAtMost(ThemeMode.entries.lastIndex)) { d.theme },
                fontScale = FontScale.entries.getOrElse(prefs.getInt("fontScale", 1).coerceAtMost(FontScale.entries.lastIndex)) { d.fontScale },
                hiRes = prefs.getBoolean("hiRes", d.hiRes),
                keepScreenOn = prefs.getBoolean("screenOn", d.keepScreenOn),
                lyricSize = prefs.getInt("lyricSize", d.lyricSize),
                infoLocale = prefs.getString("infoLocale", d.infoLocale) ?: d.infoLocale,
                pauseOnSpeaker = prefs.getBoolean("pauseOnSpeaker", d.pauseOnSpeaker),
                blockWords = block,
                allowWords = allow,
                preloadNext = prefs.getBoolean("preloadNext", d.preloadNext),
                debugLog = prefs.getBoolean("debugLog", d.debugLog),
                showsTotalDuration = prefs.getBoolean("showsTotalDuration", d.showsTotalDuration),
                // 旧版只有封面取色开关：开→全局封面、关→全局壁纸，播放器跟随全局
                globalTheme = GlobalThemeSource.entries.getOrElse(
                    prefs.getInt(
                        "globalTheme",
                        if (prefs.getBoolean("coverColor", true)) GlobalThemeSource.COVER.ordinal
                        else GlobalThemeSource.WALLPAPER.ordinal,
                    ).coerceAtMost(GlobalThemeSource.entries.lastIndex),
                ) { d.globalTheme },
                seedColor = migrateSeedColor(prefs.getInt("seedColor", d.seedColor)),
                playerTheme = PlayerThemeSource.entries.getOrElse(
                    prefs.getInt("playerTheme", 0).coerceAtMost(PlayerThemeSource.entries.lastIndex),
                ) { d.playerTheme },
                onlineSubtitles = prefs.getBoolean("onlineSubtitles", d.onlineSubtitles),
            )
        }
        set(v) = edit {
            it[intPreferencesKey("theme")] = v.theme.ordinal
            it[intPreferencesKey("fontScale")] = v.fontScale.ordinal
            it[booleanPreferencesKey("hiRes")] = v.hiRes
            it[booleanPreferencesKey("screenOn")] = v.keepScreenOn
            it[intPreferencesKey("lyricSize")] = v.lyricSize
            it[stringPreferencesKey("infoLocale")] = v.infoLocale
            it[booleanPreferencesKey("pauseOnSpeaker")] = v.pauseOnSpeaker
            it[stringPreferencesKey("blockWords")] = v.blockWords
            it[stringPreferencesKey("allowWords")] = v.allowWords
            it[booleanPreferencesKey("preloadNext")] = v.preloadNext
            it[booleanPreferencesKey("debugLog")] = v.debugLog
            it[booleanPreferencesKey("showsTotalDuration")] = v.showsTotalDuration
            it[intPreferencesKey("globalTheme")] = v.globalTheme.ordinal
            it[intPreferencesKey("seedColor")] = v.seedColor
            it[intPreferencesKey("playerTheme")] = v.playerTheme.ordinal
            // 降级兼容：旧版只认封面取色开关，按全局来源回写
            it[booleanPreferencesKey("coverColor")] = v.globalTheme == GlobalThemeSource.COVER
            it.remove(intPreferencesKey("paletteStyle")) // 调色板风格已删，清旧键
            it[booleanPreferencesKey("onlineSubtitles")] = v.onlineSubtitles
            // 已删设置字段的旧存档键（审计 32/33）：写设置时一并清掉，不留残留
            it.remove(booleanPreferencesKey("resume"))
            it.remove(intPreferencesKey("rewind"))
            it.remove(booleanPreferencesKey("autoScan"))
            it.remove(booleanPreferencesKey("onlineCovers"))
            it.remove(booleanPreferencesKey("swipeHud"))
        }

    /**
     * 最近一张封面的种子色（封面取色冷启动首帧用，Sona 同做法只存最近一色）：
     * 进程重启后播放状态恢复前先用它上色，避免首帧壁纸色再跳封面色。
     * 0 表示没有存过。只存种子不存封面地址，恢复后按当前封面重新取色覆盖。
     */
    var lastCoverSeed: Int
        get() = prefs.getInt("lastCoverSeed", 0)
        set(v) = edit { it[intPreferencesKey("lastCoverSeed")] = v }

    /**
     * 在线页快捷卡片的封面（审计 12）：按账号空间存，来源 → 作品编号。
     * 旧全局键由第一个读取的空间认领（归升级时当前账号/未登录空间），
     * 认领后删旧键；之后换账号只读自己空间的封面。
     */
    fun tileCovers(scope: String): Map<String, Long> {
        val prefix = "tileCover:$scope|"
        val scoped = prefs.all.mapNotNull { (key, value) ->
            val id = (value as? Number)?.toLong() ?: return@mapNotNull null
            if (key.startsWith(prefix) && id > 0) key.removePrefix(prefix) to id else null
        }.toMap()
        if (scoped.isNotEmpty()) return scoped
        val legacy = prefs.all.mapNotNull { (key, value) ->
            val source = AccountScope.legacyTileCoverSource(key) ?: return@mapNotNull null
            val id = (value as? Number)?.toLong() ?: return@mapNotNull null
            if (id > 0) source to id else null
        }.toMap()
        if (legacy.isNotEmpty()) edit {
            legacy.forEach { (source, id) ->
                it[longPreferencesKey(AccountScope.tileCoverKey(scope, source))] = id
                it.remove(longPreferencesKey("tileCover:$source"))
            }
        }
        return legacy
    }

    fun saveTileCover(scope: String, source: String, id: Long?) =
        edit {
            val key = longPreferencesKey(AccountScope.tileCoverKey(scope, source))
            if (id == null) it.remove(key) else it[key] = id
        }

    /** 各作品单独选择的资料语言，没选过的用 [Settings.infoLocale]。 */
    fun locales(): Map<String, String> = prefs.all.mapNotNull { (key, value) ->
        if (key.startsWith("locale:") && value is String) key.removePrefix("locale:") to value else null
    }.toMap()

    fun saveLocale(code: String, locale: String) = edit { it[stringPreferencesKey("locale:$code")] = locale; }

    var dsp: DspSettings
        get() = DspSettings(
            swap = prefs.getBoolean("swap", false),
            mono = prefs.getBoolean("mono", false),
            balance = prefs.getFloat("balance", 0f),
            boostDb = prefs.getFloat("boost", 0f),
        )
        set(v) = edit { it[booleanPreferencesKey("swap")] = v.swap; it[booleanPreferencesKey("mono")] = v.mono;
             it[floatPreferencesKey("balance")] = v.balance; it[floatPreferencesKey("boost")] = v.boostDb; }

    var speed: Float
        get() = prefs.getFloat("speed", 1f).takeIf { it.isFinite() && it > 0f }?.coerceIn(0.25f, 4f) ?: 1f
        set(value) = edit { it[floatPreferencesKey("speed")] = value; }

    var roots: Set<String>
        get() = prefs.getStringSet("roots", emptySet()).orEmpty().toSet()
        set(value) = edit { it[stringSetPreferencesKey("roots")] = value; }

    var floating: FloatingConfig
        get() = FloatingConfig(
            enabled = prefs.getBoolean("floatOn", false),
            locked = prefs.getBoolean("floatLocked", false),
            textSize = prefs.getInt("floatSize", 18),
            color = prefs.getInt("floatColor", 0),
            y = prefs.getInt("floatY", -1),
            alpha = prefs.getInt("floatAlpha", 100),
        )
        set(v) = edit {
            it[booleanPreferencesKey("floatOn")] = v.enabled
            it[booleanPreferencesKey("floatLocked")] = v.locked
            it[intPreferencesKey("floatSize")] = v.textSize
            it[intPreferencesKey("floatColor")] = v.color
            it[intPreferencesKey("floatY")] = v.y
            it[intPreferencesKey("floatAlpha")] = v.alpha
        }

    fun position(uri: String): Long = playbackState.position(uri)
    fun positions(): Map<String, Long> = playbackState.positions()

    /** 存进度：有进度即取消已听标记（听完重听一半不再打勾）。 */
    fun savePosition(uri: String, ms: Long) = playbackState.savePosition(uri, ms)

    fun isFinished(uri: String): Boolean = playbackState.isFinished(uri)
    fun markFinished(uri: String) = playbackState.markFinished(uri)
    fun unmarkFinished(uri: String) = playbackState.unmarkFinished(uri)
    fun finishedSet(): Set<String> = playbackState.finishedSet()

    fun markPlayed(workKey: String) = playbackState.markPlayed(workKey)
    fun playedTimes(): Map<String, Long> = playbackState.playedTimes()

    /** 每部作品自己的上次曲目（作品 key → 曲目 uri）：多文件夹作品靠它定续播版本，不与全局上次曲目串扰。 */
    fun workLastTrack(workKey: String): String? = prefs.getString("workLast:$workKey", null)
    fun workLastTracks(): Map<String, String> = prefs.all.entries
        .filter { it.key.startsWith("workLast:") }
        .mapNotNull { (k, v) -> (v as? String)?.let { k.removePrefix("workLast:") to it } }
        .toMap()
    fun saveWorkLastTrack(workKey: String, uri: String) =
        edit { it[stringPreferencesKey("workLast:$workKey")] = uri; }

    /** 清历史：最近播放、进度、已听、每部作品的上次曲目一并清。 */
    fun clearHistory() {
        playbackState.clearAll()
        edit { prefs -> prefs.asMap().keys.filter { it.name.startsWith("workLast:") }
            .forEach { prefs.remove(stringPreferencesKey(it.name)) } }
    }

    /**
     * 扫描后回收失效记录：本地文件（file:/content:）已不存在的进度/已听删掉，
     * 不存在的作品最近播放删掉；在线地址（http 等）不动。文件搬移迁移须先于本清理。
     */
    fun pruneStale(validUris: Set<String>, validWorkKeys: Set<String>) {
        fun staleLocal(key: String) =
            (key.startsWith("file:") || key.startsWith("content:")) && key !in validUris
        playbackState.pruneStale(validUris, validWorkKeys)
        edit { prefs ->
            prefs.asMap().entries.filter { (key, value) ->
                key.name.startsWith("workLast:") &&
                    (key.name.removePrefix("workLast:") !in validWorkKeys ||
                        (value as? String)?.let(::staleLocal) == true)
            }.forEach { prefs.remove(stringPreferencesKey(it.key.name)) }
        }
    }

    fun lyricOffset(uri: String): Long = prefs.getLong("offset:$uri", 0L)
    fun saveLyricOffset(uri: String, ms: Long) = edit { it[longPreferencesKey("offset:$uri")] = ms; }

    /**
     * 手动选择的字幕：地址、文件名（决定解析格式）与来源身份键
     * （字幕菜单选中态用，见 core.SubtitleSelection；旧记录无此键为 null）。
     */
    data class ManualSubtitle(val uri: String, val name: String, val sourceKey: String?)

    fun manualSubtitle(uri: String): ManualSubtitle? {
        val subtitle = prefs.getString("sub:$uri", null) ?: return null
        return ManualSubtitle(
            subtitle,
            prefs.getString("subName:$uri", null) ?: "subtitle.vtt",
            prefs.getString("subSrc:$uri", null),
        )
    }

    fun saveManualSubtitle(uri: String, subtitle: String, name: String, sourceKey: String? = null) =
        edit {
            it[stringPreferencesKey("sub:$uri")] = subtitle
            it[stringPreferencesKey("subName:$uri")] = name
            if (sourceKey == null) it.remove(stringPreferencesKey("subSrc:$uri"))
            else it[stringPreferencesKey("subSrc:$uri")] = sourceKey
        }

    /** 手动字幕是关键写（审计 7）：用户点选后等落盘再套用，被杀不丢选择。 */
    suspend fun saveManualSubtitleNow(uri: String, subtitle: String, name: String, sourceKey: String? = null) =
        prefs.editNow {
            it[stringPreferencesKey("sub:$uri")] = subtitle
            it[stringPreferencesKey("subName:$uri")] = name
            if (sourceKey == null) it.remove(stringPreferencesKey("subSrc:$uri"))
            else it[stringPreferencesKey("subSrc:$uri")] = sourceKey
        }

    /** 同一批文件换了地址时，把进度、已听、字幕设置和队列带过去。 */
    fun migrate(moved: Map<String, String>) {
        if (moved.isEmpty()) return
        for ((old, new) in moved) {
            position(old).takeIf { it > 0 }?.let { savePosition(new, it) }
            if (isFinished(old)) markFinished(new)
            lyricOffset(old).takeIf { it != 0L }?.let { saveLyricOffset(new, it) }
            manualSubtitle(old)?.let { saveManualSubtitle(new, it.uri, it.name, it.sourceKey) }
        }
        queue = queue.map { moved[it] ?: it }
        lastTrack = lastTrack?.let { moved[it] ?: it }
        workLastTracks().forEach { (workKey, uri) -> moved[uri]?.let { saveWorkLastTrack(workKey, it) } }
    }

    /** 文件夹选择器上次停留的位置。 */
    var pickerDir: String?
        get() = prefs.getString("pickerDir", null)
        set(value) = edit { if (value == null) it.remove(stringPreferencesKey("pickerDir")) else it[stringPreferencesKey("pickerDir")] = value; }

    /** 字幕文件选择器上次停留的位置。 */
    var subtitlePickerDir: String?
        get() = prefs.getString("subtitlePickerDir", null)
        set(value) = edit { if (value == null) it.remove(stringPreferencesKey("subtitlePickerDir")) else it[stringPreferencesKey("subtitlePickerDir")] = value; }

    private fun putOrRemove(prefix: String, key: String, value: String?) =
        edit { if (value == null) it.remove(stringPreferencesKey("$prefix$key")) else it[stringPreferencesKey("$prefix$key")] = value }

    fun customCover(workKey: String): String? = prefs.getString("cover:$workKey", null)

    /** 全部手动封面一次读出（目录合成用，审计 19：逐作品查是 O(作品×键数) 线性扫描）。 */
    fun customCovers(): Map<String, String> = prefs.all.mapNotNull { (key, value) ->
        if (key.startsWith("cover:") && value is String) key.removePrefix("cover:") to value else null
    }.toMap()
    fun saveCustomCover(workKey: String, uri: String?) = putOrRemove("cover:", workKey, uri)

    /** 手动绑定的作品编号。 */
    fun boundCode(workKey: String): String? = prefs.getString("code:$workKey", null)

    /** 全部手动绑定编号一次读出（目录合成用，审计 19）。 */
    fun boundCodes(): Map<String, String> = prefs.all.mapNotNull { (key, value) ->
        if (key.startsWith("code:") && value is String) key.removePrefix("code:") to value else null
    }.toMap()
    fun saveBoundCode(workKey: String, code: String?) = putOrRemove("code:", workKey, code)

    var queue: List<String>
        get() = runCatching {
            AppJson.decodeFromString<List<String>>(prefs.getString("queue", "[]") ?: "[]")
        }.getOrDefault(emptyList())
        set(value) = edit { it[stringPreferencesKey("queue")] = AppJson.encodeToString(value); }

    /**
     * 看过的在线作品（审计 12）：按账号空间存（JSON 数组，最近在前）。
     * 旧全局键由第一个读取的空间认领（归升级时当前账号/未登录空间），
     * 认领后删旧键，换账号历史随之切换、互不串。
     */
    fun onlineHistory(scope: String): String {
        val scoped = prefs.getString(AccountScope.historyKey(scope), null)
        val legacy = prefs.getString("onlineHistory", null)
        return when (AccountScope.legacyClaim(scoped != null, legacy != null)) {
            AccountScope.LegacyClaim.USE_SCOPED -> scoped!!
            AccountScope.LegacyClaim.CLAIM_LEGACY -> {
                edit {
                    it[stringPreferencesKey(AccountScope.historyKey(scope))] = legacy!!
                    it.remove(stringPreferencesKey("onlineHistory"))
                }
                legacy!!
            }
            AccountScope.LegacyClaim.USE_DEFAULT -> "[]"
        }
    }

    fun setOnlineHistory(scope: String, value: String) = edit {
        it[stringPreferencesKey(AccountScope.historyKey(scope))] = value
        it.remove(stringPreferencesKey("onlineHistory"))
    }

    /** 上次在线播放的作品与所在目录（按账号空间，审计 12 同类全局键）。 */
    fun onlineResume(scope: String): String? {
        val scoped = prefs.getString(AccountScope.resumeKey(scope), null)
        val legacy = prefs.getString("onlineResume", null)
        return when (AccountScope.legacyClaim(scoped != null, legacy != null)) {
            AccountScope.LegacyClaim.USE_SCOPED -> scoped
            AccountScope.LegacyClaim.CLAIM_LEGACY -> {
                edit {
                    it[stringPreferencesKey(AccountScope.resumeKey(scope))] = legacy!!
                    it.remove(stringPreferencesKey("onlineResume"))
                }
                legacy
            }
            AccountScope.LegacyClaim.USE_DEFAULT -> null
        }
    }

    /** 清空全部空间的在线续播存档（停播清队列时用，不分账号）。 */
    fun clearOnlineResumeAll() = edit { prefs ->
        prefs.asMap().keys
            .filter { it.name == "onlineResume" || it.name.startsWith("onlineResume|") }
            .forEach { prefs.remove(stringPreferencesKey(it.name)) }
    }

    fun setOnlineResume(scope: String, value: String?) = edit {
        val key = stringPreferencesKey(AccountScope.resumeKey(scope))
        if (value == null) it.remove(key) else it[key] = value
        it.remove(stringPreferencesKey("onlineResume"))
    }

    /** 收藏的标签、声优、社团（JSON 数组）。 */
    var favorites: String
        get() = prefs.getString("favorites", "[]") ?: "[]"
        set(value) = edit { it[stringPreferencesKey("favorites")] = value; }

    /** 网页站点（jp、a18）的收藏与历史作品（JSON 数组）；[shelf] 为 favorites 或 history。 */
    fun siteShelf(site: String, shelf: String): String = prefs.getString("site:$site:$shelf", "[]") ?: "[]"

    /** 站点收藏/历史旧 JSON 是否已迁移（按站点记标记，迁移只跑一次）。 */
    fun siteShelfMigrated(site: String): Boolean = prefs.getBoolean("siteShelfMigrated:$site", false)
    fun markSiteShelfMigrated(site: String) = edit { it[booleanPreferencesKey("siteShelfMigrated:$site")] = true }

    /** 站点收藏/历史已迁 Room：旧 JSON 键导入后删除，不留双份数据。 */
    fun removeSiteShelf(site: String, shelf: String) {
        DebugLog.log("migrate") { "删除站点收藏/历史旧 JSON 键 site=$site shelf=$shelf" }
        edit { it.remove(stringPreferencesKey("site:$site:$shelf")) }
    }

    /** 收藏的本地作品（作品 key，JSON 数组）。 */
    var localFavorites: String
        get() = prefs.getString("localFavorites", "[]") ?: "[]"
        set(value) = edit { it[stringPreferencesKey("localFavorites")] = value; }

    /** 在线页当前的站点：asmr、jp（JPASMR）或 a18（ASMR18）。 */
    var onlineSite: String
        get() = prefs.getString("onlineSite", "asmr") ?: "asmr"
        set(value) = edit { it[stringPreferencesKey("onlineSite")] = value; }

    // ---- 收藏同步状态（独立 sync 文件单源）----
    // 同步桶/HLC 只存 sync 文件，不再镜像进主库：镜像是为装回旧版保留的
    // 回滚妥协，且主库整文件解析在启动屏门控内，镜像拖慢冷启动。
    // 旧主库镜像只做一次性播种迁移，播种后删除主库里的同步键。
    // 主库或 sync 文件损坏时置失效标记（跨文件持久），同步禁止对账/推送
    // 删除，只许以桶+云端为准恢复快照，恢复完成才清标记。

    /** 主库损坏/读失败：收藏与黑白名单快照是假空，禁止拿它对账打墓碑。 */
    val snapshotInvalid: Boolean
        get() = !syncInvalidCleared &&
            (prefs.loadFailed || syncPrefs.getBoolean("snapshotInvalid", false))

    /** sync 文件损坏/读失败：同步桶是假空，禁止拿快照新戳压过云端墓碑。 */
    val syncStateInvalid: Boolean
        get() = !syncInvalidCleared &&
            (syncPrefs.loadFailed || prefs.getBoolean("syncStateInvalid", false))

    @Volatile private var syncInvalidCleared = false

    /** 云端恢复完成：清失效标记（本进程的 loadFailed 也不再算失效）。 */
    fun clearSyncInvalid() {
        syncInvalidCleared = true
        syncPrefs.edit { it.remove(booleanPreferencesKey("snapshotInvalid")) }
        prefs.edit { it.remove(booleanPreferencesKey("syncStateInvalid")) }
    }

    /** 旧主库同步镜像一次性播种到 sync 文件，随后删主库同步键，不留双份。 */
    private fun seedSyncStoreIfNeeded() {
        val mirror = prefs.all.filterKeys {
            it.startsWith("syncEntries") || it in SYNC_KEYS
        }
        if (mirror.isEmpty()) return
        if (!syncPrefs.getBoolean("syncStoreV1", false)) {
            syncPrefs.edit {
                it[booleanPreferencesKey("syncStoreV1")] = true
                mirror.forEach { (key, value) -> putAny(it, key, value) }
            }
        }
        edit { target ->
            mirror.keys.forEach { key ->
                when (mirror[key]) {
                    is String -> target.remove(stringPreferencesKey(key))
                    is Boolean -> target.remove(booleanPreferencesKey(key))
                    is Long -> target.remove(longPreferencesKey(key))
                    is Int -> target.remove(intPreferencesKey(key))
                    is Float -> target.remove(floatPreferencesKey(key))
                }
            }
        }
    }

    private fun putAny(target: MutablePreferences, key: String, value: Any) {
        when (value) {
            is String -> target[stringPreferencesKey(key)] = value
            is Boolean -> target[booleanPreferencesKey(key)] = value
            is Long -> target[longPreferencesKey(key)] = value
            is Int -> target[intPreferencesKey(key)] = value
            is Float -> target[floatPreferencesKey(key)] = value
        }
    }

    /** 收藏最后一次改动的时间（秒）、是否还没推到云端、云端数据属于哪个账号空间。 */
    var favoritesAt: Long
        get() = syncPrefs.getLong("favoritesAt", 0L)
        set(value) = editSync { it[longPreferencesKey("favoritesAt")] = value }
    var favoritesDirty: Boolean
        get() = syncPrefs.getBoolean("favoritesDirty", false)
        set(value) = editSync { it[booleanPreferencesKey("favoritesDirty")] = value }
    /** OR-Set 同步条目旧单桶（JSON 数组）；新桶按账号空间分键，见 [syncBucket]。 */
    var syncEntries: String
        get() = syncPrefs.getString("syncEntries", "[]") ?: "[]"
        set(value) = editSync { it[stringPreferencesKey("syncEntries")] = value }
    var favoritesOwner: String?
        get() = syncPrefs.getString("favoritesOwner", null)
        set(value) = editSync {
            if (value == null) it.remove(stringPreferencesKey("favoritesOwner"))
            else it[stringPreferencesKey("favoritesOwner")] = value
        }

    /** 按账号空间分开的同步条目桶（审计 37：键含站点地址+账号）；不存在返回 null。 */
    fun syncBucket(key: String): String? = syncPrefs.getString("syncEntries:$key", null)

    /**
     * 旧桶认领迁移（审计 37）：新空间桶不存在而旧键（只有账号名）存在时，
     * 把旧桶整份搬到新键并删旧键，旧桶数据不丢；
     * 第一个读取的同名空间认领，之后其他实例同名账号从空桶开始、不串。
     */
    fun claimLegacySyncBucket(legacyKey: String, newKey: String): String? {
        syncBucket(newKey)?.let { return it }
        val legacy = syncPrefs.getString("syncEntries:$legacyKey", null) ?: return null
        editSync {
            it[stringPreferencesKey("syncEntries:$newKey")] = legacy
            it.remove(stringPreferencesKey("syncEntries:$legacyKey"))
        }
        return legacy
    }

    /** 未登录桶的条目源自哪个账号空间（退出后改动只回该空间，不串到别的账号/实例）。 */
    val syncLocalBase: String? get() = syncPrefs.getString("syncLocalBase", null)

    /** 混合逻辑时钟水位，重启不回退。 */
    val syncHlc: Long get() = syncPrefs.getLong("syncHlc", 0L)

    val syncLastSuccessAt: Long get() = syncPrefs.getLong("syncLastSuccessAt", 0L)
    val syncLastError: String? get() = syncPrefs.getString("syncLastError", null)
    val syncNeedsRepair: Boolean get() = syncPrefs.getBoolean("syncNeedsRepair", false)

    /** 同步状态只写 sync 文件单源。 */
    private fun editSync(transform: (MutablePreferences) -> Unit) {
        syncPrefs.edit {
            it[booleanPreferencesKey("syncStoreV1")] = true
            transform(it)
        }
    }

    private suspend fun editSyncNow(transform: (MutablePreferences) -> Unit) {
        syncPrefs.editNow {
            it[booleanPreferencesKey("syncStoreV1")] = true
            transform(it)
        }
    }

    private fun syncStateTransform(
        bucketKey: String?,
        entriesJson: String?,
        dirty: Boolean,
        owner: String?,
        atSec: Long,
        hlc: Long,
        lastSuccessAt: Long,
        lastError: String?,
        needsRepair: Boolean,
        localBase: String?,
    ): (MutablePreferences) -> Unit = {
        if (bucketKey != null && entriesJson != null) {
            it[stringPreferencesKey("syncEntries:$bucketKey")] = entriesJson
        }
        it[booleanPreferencesKey("favoritesDirty")] = dirty
        if (owner == null) it.remove(stringPreferencesKey("favoritesOwner"))
        else it[stringPreferencesKey("favoritesOwner")] = owner
        it[longPreferencesKey("favoritesAt")] = atSec
        it[longPreferencesKey("syncHlc")] = hlc
        it[longPreferencesKey("syncLastSuccessAt")] = lastSuccessAt
        if (lastError == null) it.remove(stringPreferencesKey("syncLastError"))
        else it[stringPreferencesKey("syncLastError")] = lastError
        it[booleanPreferencesKey("syncNeedsRepair")] = needsRepair
        if (localBase == null) it.remove(stringPreferencesKey("syncLocalBase"))
        else it[stringPreferencesKey("syncLocalBase")] = localBase
    }

    /**
     * 同步状态一次落盘：条目桶、dirty、owner、时间、HLC、状态同批写入，
     * 不再逐项 edit 互相竞态。内存真源在 FavoriteSync，这里只负责持久化。
     */
    fun saveSyncState(
        bucketKey: String?,
        entriesJson: String?,
        dirty: Boolean,
        owner: String?,
        atSec: Long,
        hlc: Long,
        lastSuccessAt: Long,
        lastError: String?,
        needsRepair: Boolean,
        localBase: String?,
    ) = editSync(
        syncStateTransform(bucketKey, entriesJson, dirty, owner, atSec, hlc, lastSuccessAt, lastError, needsRepair, localBase)
    )

    /** 同步墓碑是关键写（审计 7）：等落盘才返回，被杀不丢删除记录。 */
    suspend fun saveSyncStateNow(
        bucketKey: String?,
        entriesJson: String?,
        dirty: Boolean,
        owner: String?,
        atSec: Long,
        hlc: Long,
        lastSuccessAt: Long,
        lastError: String?,
        needsRepair: Boolean,
        localBase: String?,
    ) = editSyncNow(
        syncStateTransform(bucketKey, entriesJson, dirty, owner, atSec, hlc, lastSuccessAt, lastError, needsRepair, localBase)
    )

    var lastTrack: String?
        get() = prefs.getString("last", null)
        set(value) = edit { if (value == null) it.remove(stringPreferencesKey("last")) else it[stringPreferencesKey("last")] = value; }

    var autoUpdate: Boolean
        get() = prefs.getBoolean("autoUpdate", true)
        set(value) = edit { it[booleanPreferencesKey("autoUpdate")] = value; }

    /** 是否停留在在线（ASMRONE）模式。 */
    var onlineMode: Boolean
        get() = prefs.getBoolean("online", false)
        set(value) = edit { it[booleanPreferencesKey("online")] = value; }

    // ---- 账号令牌（审计 21）：独立 secrets 文件，备份规则排除 ----
    // 旧版令牌与设置同在主库，云备份/迁移会把双站 Bearer 一并带走。
    // 现在令牌+用户名存 secrets 文件（云备份与换机迁移都排除，换机需重新登录），
    // 设置/历史等仍可随换机迁移。旧主库里的令牌首次启动搬入 secrets 并删旧键；
    // 装回旧版时旧版读不到令牌、表现为未登录（数据不丢，重新登录即可）。
    // 未做 Keystore 加密：备份面已排除，剩余风险是已解锁/Root 设备直接读
    // 应用沙箱，那种情形 Keystore 密钥同样可被本应用进程调用解密，收益有限，
    // 而密钥失效会让登录态无声丢失，故不引入。

    /** 旧主库令牌搬入 secrets 并删旧键：灌入后跑（ready 前跑会读到空镜像漏迁）。 */
    private fun migrateLegacySecrets() {
        val legacyKeys = listOf("onlineToken", "onlineUser", "emoeToken", "emoeUser")
        val legacy = legacyKeys.mapNotNull { key ->
            prefs.getString(key, null)?.let { key to it }
        }.toMap()
        if (legacy.isNotEmpty()) {
            // 判定在 transform 外捕获：transform 会被乐观执行+落盘执行两次，
            // 里面读镜像状态第二次会读到乐观值而跳过落盘
            val toCopy = legacy.filterKeys { secrets.getString(it, null) == null }
            if (toCopy.isNotEmpty()) secrets.edit {
                toCopy.forEach { (key, value) -> it[stringPreferencesKey(key)] = value }
            }
            edit { legacyKeys.forEach { key -> it.remove(stringPreferencesKey(key)) } }
        }
    }

    private fun secret(key: String): String? =
        secrets.getString(key, null) ?: prefs.getString(key, null)

    private fun setSecret(key: String, value: String?) {
        secrets.edit {
            if (value == null) it.remove(stringPreferencesKey(key))
            else it[stringPreferencesKey(key)] = value
        }
        // 主库旧键一并清掉，不留第二份令牌
        if (prefs.contains(key)) edit { it.remove(stringPreferencesKey(key)) }
    }

    /** 令牌+用户名关键写（审计 7）：等落盘才返回，登录/退出被杀不回滚状态。 */
    suspend fun saveOnlineAccountNow(token: String?, user: String?) {
        secrets.editNow {
            if (token == null) it.remove(stringPreferencesKey("onlineToken"))
            else it[stringPreferencesKey("onlineToken")] = token
            if (user == null) it.remove(stringPreferencesKey("onlineUser"))
            else it[stringPreferencesKey("onlineUser")] = user
        }
        prefs.editNow {
            it.remove(stringPreferencesKey("onlineToken"))
            it.remove(stringPreferencesKey("onlineUser"))
        }
    }

    suspend fun saveEmoeAccountNow(token: String?, user: String?) {
        secrets.editNow {
            if (token == null) it.remove(stringPreferencesKey("emoeToken"))
            else it[stringPreferencesKey("emoeToken")] = token
            if (user == null) it.remove(stringPreferencesKey("emoeUser"))
            else it[stringPreferencesKey("emoeUser")] = user
        }
        prefs.editNow {
            it.remove(stringPreferencesKey("emoeToken"))
            it.remove(stringPreferencesKey("emoeUser"))
        }
    }

    var onlineToken: String?
        get() = secret("onlineToken")
        set(value) = setSecret("onlineToken", value)

    var onlineUser: String?
        get() = secret("onlineUser")
        set(value) = setSecret("onlineUser", value)

    var onlineHost: String?
        get() = prefs.getString("onlineHost", null)
        set(value) = edit { if (value == null) it.remove(stringPreferencesKey("onlineHost")) else it[stringPreferencesKey("onlineHost")] = value; }

    /** EMOE 账号令牌与用户名（与 ASMRONE 分开存，互不影响；同在 secrets 文件）。 */
    var emoeToken: String?
        get() = secret("emoeToken")
        set(value) = setSecret("emoeToken", value)

    var emoeUser: String?
        get() = secret("emoeUser")
        set(value) = setSecret("emoeUser", value)

    /**
     * EMOE 云端历史里被用户在本机清掉的作品 key（逗号分隔）：云端无删除接口，合并时不再灌回来。
     * 按账号空间分开存：一个账号清掉的历史不影响另一个账号的合并。
     * 旧版无空间键由第一个读到的空间认领（升级时当前账号/未登录空间），认领后删旧键不串号。
     */
    fun emoeHistoryHidden(scope: String): String {
        prefs.getString("emoeHistoryHidden:$scope", null)?.let { return it }
        val legacy = prefs.getString("emoeHistoryHidden", "") ?: ""
        if (legacy.isNotEmpty()) edit {
            it[stringPreferencesKey("emoeHistoryHidden:$scope")] = legacy
            it.remove(stringPreferencesKey("emoeHistoryHidden"))
        }
        return legacy
    }

    fun setEmoeHistoryHidden(scope: String, value: String) = edit {
        it[stringPreferencesKey("emoeHistoryHidden:$scope")] = value
        it.remove(stringPreferencesKey("emoeHistoryHidden"))
    }

    var permissionsGranted: Boolean
        get() = prefs.getBoolean("granted", false)
        set(value) = edit { it[booleanPreferencesKey("granted")] = value; }

    var lastUpdateCheck: Long
        get() = prefs.getLong("updateCheck", 0L)
        set(value) = edit { it[longPreferencesKey("updateCheck")] = value; }

    private companion object {
        /** 同步状态键（旧主库镜像播种/清理时与 syncEntries* 一并处理）。 */
        val SYNC_KEYS = setOf(
            "favoritesAt", "favoritesDirty", "favoritesOwner", "syncLocalBase",
            "syncHlc", "syncLastSuccessAt", "syncLastError", "syncNeedsRepair",
        )
    }
}
