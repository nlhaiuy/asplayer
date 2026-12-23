package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.diagnostics.DebugLog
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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.SearchSyntax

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

enum class ThemeMode(val label: String) { SYSTEM("跟随系统"), LIGHT("浅色"), DARK("深色") }

/** 全应用字体大小档位：乘在系统 fontScale 之上，经 LocalDensity 全局生效。 */
enum class FontScale(val label: String, val factor: Float) {
    SMALL("小", 0.9f), STANDARD("标准", 1.0f), LARGE("大", 1.15f)
}

data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val fontScale: FontScale = FontScale.STANDARD,
    val hiRes: Boolean = true,
    val resume: Boolean = true,
    val rewindSeconds: Int = 3,
    val keepScreenOn: Boolean = false,
    val lyricSize: Int = 22,
    val autoScan: Boolean = true,
    val onlineInfo: Boolean = true,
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
    /** 上滑测试工具开关（诊断用，默认关）：开启后列表左下角显示位移读数。 */
    val swipeHud: Boolean = false,
    /** 页签诊断工具开关（诊断用，默认关）：开启后页签行下方显示帧/轨迹读数。 */
    /** 进度条右端显示总时长（true）还是剩余时间（false），Sona 同为持久化设置。 */
    val showsTotalDuration: Boolean = false,
    /** 封面取色：全应用配色跟随当前播放封面（默认开，参照 Sona 默认动态色）。 */
    val coverColor: Boolean = true,
    /** 在线字幕源（默认开）：关=不刷新索引/不下载/徽标筛选不计在线/播放不取在线，已缓存保留。 */
    val onlineSubtitles: Boolean = true,
)


private val Context.asplayerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "asplayer",
    produceMigrations = { listOf(SharedPreferencesMigration(it, "asplayer")) },
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)
private val Context.positionsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "positions",
    produceMigrations = { listOf(SharedPreferencesMigration(it, "positions")) },
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)
private val Context.finishedDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "finished",
    produceMigrations = { listOf(SharedPreferencesMigration(it, "finished")) },
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)
private val Context.playedDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "played",
    produceMigrations = { listOf(SharedPreferencesMigration(it, "played")) },
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * Preferences DataStore 的状态持有者：数据以 [StateFlow] 暴露（官方推荐的读法），
 * 写走 DataStore.edit 异步落盘。旧版 SharedPreferences 数据由 SharedPreferencesMigration 自动搬过来。
 * 同步 getter 读 StateFlow 当前值，供启动期与非协程调用方使用。
 */
private class Prefs(private val store: DataStore<Preferences>) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val state: StateFlow<Preferences> = store.data.stateIn(
        scope, SharingStarted.Eagerly,
        // 存档损坏/迁移异常时以空设置启动，不在启动期闪退（清除数据才能进正是这个症状）
        runCatching { runBlocking { store.data.first() } }.getOrDefault(emptyPreferences()),
    )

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

    fun edit(transform: (MutablePreferences) -> Unit) {
        scope.launch { store.edit(transform) }
    }
}

class Store(context: Context) {
    private val app = context.applicationContext
    private val prefs = Prefs(app.asplayerDataStore)
    private val positions = Prefs(app.positionsDataStore)
    private val finished = Prefs(app.finishedDataStore)
    private val played = Prefs(app.playedDataStore)

    private fun edit(transform: (MutablePreferences) -> Unit) = prefs.edit(transform)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 设置的 StateFlow：界面层 collectAsStateWithLifecycle 订阅。 */
    val settingsFlow: StateFlow<Settings> =
        prefs.state.map { settings }.stateIn(scope, SharingStarted.Eagerly, settings)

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
                resume = d.resume,
                rewindSeconds = d.rewindSeconds,
                keepScreenOn = prefs.getBoolean("screenOn", d.keepScreenOn),
                lyricSize = prefs.getInt("lyricSize", d.lyricSize),
                autoScan = d.autoScan,
                onlineInfo = d.onlineInfo,
                infoLocale = prefs.getString("infoLocale", d.infoLocale) ?: d.infoLocale,
                pauseOnSpeaker = prefs.getBoolean("pauseOnSpeaker", d.pauseOnSpeaker),
                blockWords = block,
                allowWords = allow,
                preloadNext = prefs.getBoolean("preloadNext", d.preloadNext),
                debugLog = prefs.getBoolean("debugLog", d.debugLog),
                swipeHud = prefs.getBoolean("swipeHud", d.swipeHud),
                showsTotalDuration = prefs.getBoolean("showsTotalDuration", d.showsTotalDuration),
                coverColor = prefs.getBoolean("coverColor", d.coverColor),
                onlineSubtitles = prefs.getBoolean("onlineSubtitles", d.onlineSubtitles),
            )
        }
        set(v) = edit {
            it[intPreferencesKey("theme")] = v.theme.ordinal
            it[intPreferencesKey("fontScale")] = v.fontScale.ordinal
            it[booleanPreferencesKey("hiRes")] = v.hiRes
            it[booleanPreferencesKey("resume")] = v.resume
            it[intPreferencesKey("rewind")] = v.rewindSeconds
            it[booleanPreferencesKey("screenOn")] = v.keepScreenOn
            it[intPreferencesKey("lyricSize")] = v.lyricSize
            it[booleanPreferencesKey("autoScan")] = v.autoScan
            it[booleanPreferencesKey("onlineCovers")] = v.onlineInfo
            it[stringPreferencesKey("infoLocale")] = v.infoLocale
            it[booleanPreferencesKey("pauseOnSpeaker")] = v.pauseOnSpeaker
            it[stringPreferencesKey("blockWords")] = v.blockWords
            it[stringPreferencesKey("allowWords")] = v.allowWords
            it[booleanPreferencesKey("preloadNext")] = v.preloadNext
            it[booleanPreferencesKey("debugLog")] = v.debugLog
            it[booleanPreferencesKey("swipeHud")] = v.swipeHud
            it[booleanPreferencesKey("showsTotalDuration")] = v.showsTotalDuration
            it[booleanPreferencesKey("coverColor")] = v.coverColor
            it[booleanPreferencesKey("onlineSubtitles")] = v.onlineSubtitles
        }

    /**
     * 最近一张封面的种子色（封面取色冷启动首帧用，Sona 同做法只存最近一色）：
     * 进程重启后播放状态恢复前先用它上色，避免首帧壁纸色再跳封面色。
     * 0 表示没有存过。只存种子不存封面地址，恢复后按当前封面重新取色覆盖。
     */
    var lastCoverSeed: Int
        get() = prefs.getInt("lastCoverSeed", 0)
        set(v) = edit { it[intPreferencesKey("lastCoverSeed")] = v }

    /** 在线页快捷卡片的封面：来源 → 作品编号。 */
    fun tileCovers(): Map<String, Long> = prefs.all.mapNotNull { (key, value) ->
        val id = (value as? Number)?.toLong() ?: return@mapNotNull null
        if (key.startsWith("tileCover:") && id > 0) key.removePrefix("tileCover:") to id else null
    }.toMap()

    fun saveTileCover(source: String, id: Long?) =
        edit { if (id == null) it.remove(longPreferencesKey("tileCover:$source")) else it[longPreferencesKey("tileCover:$source")] = id }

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

    fun position(uri: String): Long = positions.getLong(uri, 0L)
    fun positions(): Map<String, Long> = positions.all.mapValues { (it.value as? Long) ?: 0L }

    /** 存进度：有进度即取消已听标记（听完重听一半不再打勾）。 */
    fun savePosition(uri: String, ms: Long) {
        positions.edit { it[longPreferencesKey(uri)] = ms; }
        if (ms > 0) unmarkFinished(uri)
    }

    fun isFinished(uri: String): Boolean = finished.getBoolean(uri, false)
    fun markFinished(uri: String) = finished.edit { it[booleanPreferencesKey(uri)] = true; }
    fun unmarkFinished(uri: String) = finished.edit { it.remove(booleanPreferencesKey(uri)); }
    fun finishedSet(): Set<String> = finished.all.keys.toSet()

    fun markPlayed(workKey: String) = played.edit { it[longPreferencesKey(workKey)] = System.currentTimeMillis(); }
    fun playedTimes(): Map<String, Long> = played.all.mapValues { (it.value as? Long) ?: 0L }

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
        played.edit { it.clear() }
        positions.edit { it.clear() }
        finished.edit { it.clear() }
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
        positions.edit { prefs -> prefs.asMap().keys.map { it.name }.filter(::staleLocal).forEach { prefs.remove(longPreferencesKey(it)) } }
        finished.edit { prefs -> prefs.asMap().keys.map { it.name }.filter(::staleLocal).forEach { prefs.remove(booleanPreferencesKey(it)) } }
        played.edit { prefs -> prefs.asMap().keys.map { it.name }.filter { it !in validWorkKeys }.forEach { prefs.remove(longPreferencesKey(it)) } }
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
    fun saveCustomCover(workKey: String, uri: String?) = putOrRemove("cover:", workKey, uri)

    /** 手动绑定的作品编号。 */
    fun boundCode(workKey: String): String? = prefs.getString("code:$workKey", null)
    fun saveBoundCode(workKey: String, code: String?) = putOrRemove("code:", workKey, code)

    var queue: List<String>
        get() = runCatching {
            AppJson.decodeFromString<List<String>>(prefs.getString("queue", "[]") ?: "[]")
        }.getOrDefault(emptyList())
        set(value) = edit { it[stringPreferencesKey("queue")] = AppJson.encodeToString(value); }

    /** 看过的在线作品（站内接口结构的 JSON 数组），最近的在前。 */
    var onlineHistory: String
        get() = prefs.getString("onlineHistory", "[]") ?: "[]"
        set(value) = edit { it[stringPreferencesKey("onlineHistory")] = value; }

    /** 上次在线播放的作品与所在目录，用来在重启后接着听。 */
    var onlineResume: String?
        get() = prefs.getString("onlineResume", null)
        set(value) = edit { if (value == null) it.remove(stringPreferencesKey("onlineResume")) else it[stringPreferencesKey("onlineResume")] = value; }

    init {
        // 系列收藏功能已删除：启动一次性清掉旧存储键，不留残留数据
        if (prefs.contains("seriesFavorites")) edit { it.remove(stringPreferencesKey("seriesFavorites")) }
    }

    /** 收藏的标签、声优、社团（JSON 数组）。 */
    var favorites: String
        get() = prefs.getString("favorites", "[]") ?: "[]"
        set(value) = edit { it[stringPreferencesKey("favorites")] = value; }

    /** 网页站点（jp、a18）的收藏与历史作品（JSON 数组）；[shelf] 为 favorites 或 history。 */
    fun siteShelf(site: String, shelf: String): String = prefs.getString("site:$site:$shelf", "[]") ?: "[]"
    fun saveSiteShelf(site: String, shelf: String, json: String) = edit { it[stringPreferencesKey("site:$site:$shelf")] = json; }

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

    init {
        // 本地分区不用进度（v2.0.754 删快捷卡后残留清理）：旧收听标记键删掉，幂等
        if (prefs.contains("localProgress")) edit { it.remove(stringPreferencesKey("localProgress")) }
    }

    /** 在线页当前的站点：asmr、jp（JPASMR）或 a18（ASMR18）。 */
    var onlineSite: String
        get() = prefs.getString("onlineSite", "asmr") ?: "asmr"
        set(value) = edit { it[stringPreferencesKey("onlineSite")] = value; }

    /** 收藏最后一次改动的时间（秒）、是否还没推到云端、云端数据属于哪个账号。 */
    var favoritesAt: Long
        get() = prefs.getLong("favoritesAt", 0L)
        set(value) = edit { it[longPreferencesKey("favoritesAt")] = value; }
    var favoritesDirty: Boolean
        get() = prefs.getBoolean("favoritesDirty", false)
        set(value) = edit { it[booleanPreferencesKey("favoritesDirty")] = value; }
    /** OR-Set 同步条目（JSON 数组：键、值、时间戳、墓碑标记）。 */
    var syncEntries: String
        get() = prefs.getString("syncEntries", "[]") ?: "[]"
        set(value) = edit { it[stringPreferencesKey("syncEntries")] = value; }
    var favoritesOwner: String?
        get() = prefs.getString("favoritesOwner", null)
        set(value) = edit { if (value == null) it.remove(stringPreferencesKey("favoritesOwner")) else it[stringPreferencesKey("favoritesOwner")] = value; }

    /** 按账号分开的同步条目桶（key 为账号名，未登录桶为 __local__）；不存在返回 null。 */
    fun syncBucket(key: String): String? = prefs.getString("syncEntries:$key", null)

    /** 未登录桶的条目源自哪个账号（退出后改动只回该账号，不串到别的账号）。 */
    val syncLocalBase: String? get() = prefs.getString("syncLocalBase", null)

    /** 混合逻辑时钟水位，重启不回退。 */
    val syncHlc: Long get() = prefs.getLong("syncHlc", 0L)

    val syncLastSuccessAt: Long get() = prefs.getLong("syncLastSuccessAt", 0L)
    val syncLastError: String? get() = prefs.getString("syncLastError", null)
    val syncNeedsRepair: Boolean get() = prefs.getBoolean("syncNeedsRepair", false)

    /**
     * 同步状态一次 edit 落盘：条目桶、dirty、owner、时间、HLC、状态同批写入，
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
    ) = edit {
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

    var onlineToken: String?
        get() = prefs.getString("onlineToken", null)
        set(value) = edit { if (value == null) it.remove(stringPreferencesKey("onlineToken")) else it[stringPreferencesKey("onlineToken")] = value; }

    var onlineUser: String?
        get() = prefs.getString("onlineUser", null)
        set(value) = edit { if (value == null) it.remove(stringPreferencesKey("onlineUser")) else it[stringPreferencesKey("onlineUser")] = value; }

    var onlineHost: String?
        get() = prefs.getString("onlineHost", null)
        set(value) = edit { if (value == null) it.remove(stringPreferencesKey("onlineHost")) else it[stringPreferencesKey("onlineHost")] = value; }

    /** EMOE 账号令牌与用户名（与 ASMRONE 的 onlineToken 分开存，互不影响）。 */
    var emoeToken: String?
        get() = prefs.getString("emoeToken", null)
        set(value) = edit { if (value == null) it.remove(stringPreferencesKey("emoeToken")) else it[stringPreferencesKey("emoeToken")] = value; }

    var emoeUser: String?
        get() = prefs.getString("emoeUser", null)
        set(value) = edit { if (value == null) it.remove(stringPreferencesKey("emoeUser")) else it[stringPreferencesKey("emoeUser")] = value; }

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
}
