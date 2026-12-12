package com.nlhaiuy.asplayer.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nlhaiuy.asplayer.core.DspSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import com.nlhaiuy.asplayer.core.Json
import com.nlhaiuy.asplayer.core.SearchSyntax
import com.nlhaiuy.asplayer.core.list
import com.nlhaiuy.asplayer.core.long
import com.nlhaiuy.asplayer.core.obj
import com.nlhaiuy.asplayer.core.str

/** 悬浮歌词设置；y 为 -1 表示使用默认位置。 */
data class FloatingConfig(
    val enabled: Boolean = false,
    val locked: Boolean = false,
    val textSize: Int = 18,
    val color: Int = 0,
    val y: Int = -1,
)

enum class ThemeMode(val label: String) { SYSTEM("跟随系统"), LIGHT("浅色"), DARK("深色"), BLACK("纯黑") }

data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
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
)


private val Context.asplayerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "asplayer",
    produceMigrations = { listOf(SharedPreferencesMigration(it, "asplayer")) },
)
private val Context.positionsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "positions",
    produceMigrations = { listOf(SharedPreferencesMigration(it, "positions")) },
)
private val Context.finishedDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "finished",
    produceMigrations = { listOf(SharedPreferencesMigration(it, "finished")) },
)
private val Context.playedDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "played",
    produceMigrations = { listOf(SharedPreferencesMigration(it, "played")) },
)

/**
 * Preferences DataStore 的同步读写外壳：启动时把数据读进内存缓存，之后同步读缓存、
 * 异步落盘。旧版 SharedPreferences 数据由 SharedPreferencesMigration 自动搬过来。
 * 接口形状与 SharedPreferences 对齐，调用方不用改。
 */
private class Prefs(private val store: DataStore<Preferences>) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cache = HashMap<String, Any>()

    init {
        val initial = runBlocking { store.data.first() }
        synchronized(cache) {
            for ((key, value) in initial.asMap()) cache[key.name] = value
        }
        scope.launch {
            store.data.collect { prefs ->
                synchronized(cache) {
                    cache.clear()
                    for ((key, value) in prefs.asMap()) cache[key.name] = value
                }
            }
        }
    }

    val all: Map<String, Any> get() = synchronized(cache) { HashMap(cache) }
    fun contains(key: String): Boolean = synchronized(cache) { key in cache }
    fun getString(key: String, default: String?): String? =
        synchronized(cache) { cache[key] as? String } ?: default
    fun getInt(key: String, default: Int): Int =
        synchronized(cache) { (cache[key] as? Number)?.toInt() } ?: default
    fun getLong(key: String, default: Long): Long =
        synchronized(cache) { (cache[key] as? Number)?.toLong() } ?: default
    fun getFloat(key: String, default: Float): Float =
        synchronized(cache) { (cache[key] as? Number)?.toFloat() } ?: default
    fun getBoolean(key: String, default: Boolean): Boolean =
        synchronized(cache) { cache[key] as? Boolean } ?: default
    fun getStringSet(key: String, default: Set<String>?): Set<String>? =
        synchronized(cache) { (cache[key] as? Set<*>)?.filterIsInstance<String>()?.toSet() } ?: default

    inner class Editor {
        private val changes = LinkedHashMap<String, Any?>()
        fun putString(key: String, value: String?) = apply { changes[key] = value }
        fun putInt(key: String, value: Int) = apply { changes[key] = value }
        fun putLong(key: String, value: Long) = apply { changes[key] = value }
        fun putFloat(key: String, value: Float) = apply { changes[key] = value }
        fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
        fun putStringSet(key: String, value: Set<String>?) = apply { changes[key] = value }
        fun remove(key: String) = apply { changes[key] = null }
        fun apply() {
            synchronized(cache) {
                for ((key, value) in changes) if (value == null) cache.remove(key) else cache[key] = value
            }
            val snapshot = HashMap(changes)
            scope.launch {
                store.edit { prefs ->
                    for ((key, value) in snapshot) {
                        when (value) {
                            null -> prefs.remove(stringPreferencesKey(key))
                            is String -> prefs[stringPreferencesKey(key)] = value
                            is Int -> prefs[intPreferencesKey(key)] = value
                            is Long -> prefs[longPreferencesKey(key)] = value
                            is Float -> prefs[floatPreferencesKey(key)] = value
                            is Boolean -> prefs[booleanPreferencesKey(key)] = value
                            is Set<*> -> prefs[stringSetPreferencesKey(key)] =
                                value.filterIsInstance<String>().toSet()
                        }
                    }
                }
            }
        }
    }

    fun edit(): Editor = Editor()
}

class Store(context: Context) {
    private val app = context.applicationContext
    private val prefs = Prefs(app.asplayerDataStore)
    private val positions = Prefs(app.positionsDataStore)
    private val finished = Prefs(app.finishedDataStore)
    private val played = Prefs(app.playedDataStore)

    private fun edit() = prefs.edit()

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
                theme = ThemeMode.entries.getOrElse(prefs.getInt("theme", 0)) { d.theme },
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
            )
        }
        set(v) = edit()
            .putInt("theme", v.theme.ordinal)
            .putBoolean("hiRes", v.hiRes)
            .putBoolean("resume", v.resume)
            .putInt("rewind", v.rewindSeconds)
            .putBoolean("screenOn", v.keepScreenOn)
            .putInt("lyricSize", v.lyricSize)
            .putBoolean("autoScan", v.autoScan)
            .putBoolean("onlineCovers", v.onlineInfo)
            .putString("infoLocale", v.infoLocale)
            .putBoolean("pauseOnSpeaker", v.pauseOnSpeaker)
            .putString("blockWords", v.blockWords)
            .putString("allowWords", v.allowWords)
            .putBoolean("preloadNext", v.preloadNext)
            .apply()

    /** 在线页快捷卡片的封面：来源 → 作品编号。 */
    fun tileCovers(): Map<String, Long> = prefs.all.mapNotNull { (key, value) ->
        if (key.startsWith("tileCover:") && value is Long) key.removePrefix("tileCover:") to value else null
    }.toMap()

    fun saveTileCover(source: String, id: Long?) =
        (if (id == null) edit().remove("tileCover:$source") else edit().putLong("tileCover:$source", id)).apply()

    /** 各作品单独选择的资料语言，没选过的用 [Settings.infoLocale]。 */
    fun locales(): Map<String, String> = prefs.all.mapNotNull { (key, value) ->
        if (key.startsWith("locale:") && value is String) key.removePrefix("locale:") to value else null
    }.toMap()

    fun saveLocale(code: String, locale: String) = edit().putString("locale:$code", locale).apply()

    var dsp: DspSettings
        get() = DspSettings(
            swap = prefs.getBoolean("swap", false),
            mono = prefs.getBoolean("mono", false),
            balance = prefs.getFloat("balance", 0f),
            boostDb = prefs.getFloat("boost", 0f),
        )
        set(v) = edit().putBoolean("swap", v.swap).putBoolean("mono", v.mono)
            .putFloat("balance", v.balance).putFloat("boost", v.boostDb).apply()

    var speed: Float
        get() = prefs.getFloat("speed", 1f)
        set(value) = edit().putFloat("speed", value).apply()

    var roots: Set<String>
        get() = prefs.getStringSet("roots", emptySet()).orEmpty().toSet()
        set(value) = edit().putStringSet("roots", value).apply()

    var floating: FloatingConfig
        get() = FloatingConfig(
            enabled = prefs.getBoolean("floatOn", false),
            locked = prefs.getBoolean("floatLocked", false),
            textSize = prefs.getInt("floatSize", 18),
            color = prefs.getInt("floatColor", 0),
            y = prefs.getInt("floatY", -1),
        )
        set(v) = edit()
            .putBoolean("floatOn", v.enabled)
            .putBoolean("floatLocked", v.locked)
            .putInt("floatSize", v.textSize)
            .putInt("floatColor", v.color)
            .putInt("floatY", v.y)
            .apply()

    fun position(uri: String): Long = positions.getLong(uri, 0L)
    fun savePosition(uri: String, ms: Long) = positions.edit().putLong(uri, ms).apply()

    fun isFinished(uri: String): Boolean = finished.getBoolean(uri, false)
    fun markFinished(uri: String) = finished.edit().putBoolean(uri, true).apply()
    fun finishedSet(): Set<String> = finished.all.keys.toSet()

    fun markPlayed(workKey: String) = played.edit().putLong(workKey, System.currentTimeMillis()).apply()
    fun playedTimes(): Map<String, Long> = played.all.mapValues { (it.value as? Long) ?: 0L }

    fun lyricOffset(uri: String): Long = prefs.getLong("offset:$uri", 0L)
    fun saveLyricOffset(uri: String, ms: Long) = edit().putLong("offset:$uri", ms).apply()

    /** 手动选择的字幕：地址与文件名（文件名决定解析格式）。 */
    fun manualSubtitle(uri: String): Pair<String, String>? {
        val subtitle = prefs.getString("sub:$uri", null) ?: return null
        return subtitle to (prefs.getString("subName:$uri", null) ?: "subtitle.vtt")
    }

    fun saveManualSubtitle(uri: String, subtitle: String, name: String) =
        edit().putString("sub:$uri", subtitle).putString("subName:$uri", name).apply()

    /** 同一批文件换了地址时，把进度、已听、字幕设置和队列带过去。 */
    fun migrate(moved: Map<String, String>) {
        if (moved.isEmpty()) return
        for ((old, new) in moved) {
            position(old).takeIf { it > 0 }?.let { savePosition(new, it) }
            if (isFinished(old)) markFinished(new)
            lyricOffset(old).takeIf { it != 0L }?.let { saveLyricOffset(new, it) }
            manualSubtitle(old)?.let { saveManualSubtitle(new, it.first, it.second) }
        }
        queue = queue.map { moved[it] ?: it }
        lastTrack = lastTrack?.let { moved[it] ?: it }
    }

    /** 文件夹选择器上次停留的位置。 */
    var pickerDir: String?
        get() = prefs.getString("pickerDir", null)
        set(value) = edit().putString("pickerDir", value).apply()

    private fun putOrRemove(prefix: String, key: String, value: String?) =
        edit().apply { if (value == null) remove("$prefix$key") else putString("$prefix$key", value) }.apply()

    fun customCover(workKey: String): String? = prefs.getString("cover:$workKey", null)
    fun saveCustomCover(workKey: String, uri: String?) = putOrRemove("cover:", workKey, uri)

    /** 手动绑定的作品编号。 */
    fun boundCode(workKey: String): String? = prefs.getString("code:$workKey", null)
    fun saveBoundCode(workKey: String, code: String?) = putOrRemove("code:", workKey, code)

    var queue: List<String>
        get() = runCatching {
            Json.parse(prefs.getString("queue", "[]") ?: "[]").list().filterIsInstance<String>()
        }.getOrDefault(emptyList())
        set(value) = edit().putString("queue", Json.write(value)).apply()

    /** 看过的在线作品（站内接口结构的 JSON 数组），最近的在前。 */
    var onlineHistory: String
        get() = prefs.getString("onlineHistory", "[]") ?: "[]"
        set(value) = edit().putString("onlineHistory", value).apply()

    /** 上次在线播放的作品与所在目录，用来在重启后接着听。 */
    var onlineResume: String?
        get() = prefs.getString("onlineResume", null)
        set(value) = edit().putString("onlineResume", value).apply()

    /** 收藏的作品系列（DLsite 系列编号 → 系列名，JSON 对象）；只存在本机，不参与云端同步。 */
    var seriesFavorites: String
        get() = prefs.getString("seriesFavorites", "{}") ?: "{}"
        set(value) = edit().putString("seriesFavorites", value).apply()

    /** 收藏的标签、声优、社团（JSON 数组）。 */
    var favorites: String
        get() = prefs.getString("favorites", "[]") ?: "[]"
        set(value) = edit().putString("favorites", value).apply()

    /** 网页站点（jp、a18）的收藏与历史作品（JSON 数组）；[shelf] 为 favorites 或 history。 */
    fun siteShelf(site: String, shelf: String): String = prefs.getString("site:$site:$shelf", "[]") ?: "[]"
    fun saveSiteShelf(site: String, shelf: String, json: String) = edit().putString("site:$site:$shelf", json).apply()

    /** 收藏的本地作品（作品 key，JSON 数组）。 */
    var localFavorites: String
        get() = prefs.getString("localFavorites", "[]") ?: "[]"
        set(value) = edit().putString("localFavorites", value).apply()

    /** 在线页当前的站点：asmr、jp（japaneseasmr）或 a18（asmr18.fans）。 */
    var onlineSite: String
        get() = prefs.getString("onlineSite", "asmr") ?: "asmr"
        set(value) = edit().putString("onlineSite", value).apply()

    /** 收藏最后一次改动的时间（秒）、是否还没推到云端、云端数据属于哪个账号。 */
    var favoritesAt: Long
        get() = prefs.getLong("favoritesAt", 0L)
        set(value) = edit().putLong("favoritesAt", value).apply()
    var favoritesDirty: Boolean
        get() = prefs.getBoolean("favoritesDirty", false)
        set(value) = edit().putBoolean("favoritesDirty", value).apply()
    var favoritesOwner: String?
        get() = prefs.getString("favoritesOwner", null)
        set(value) = edit().putString("favoritesOwner", value).apply()

    var lastTrack: String?
        get() = prefs.getString("last", null)
        set(value) = edit().putString("last", value).apply()

    var autoUpdate: Boolean
        get() = prefs.getBoolean("autoUpdate", true)
        set(value) = edit().putBoolean("autoUpdate", value).apply()

    /** 是否停留在在线（asmr.one）模式。 */
    var onlineMode: Boolean
        get() = prefs.getBoolean("online", false)
        set(value) = edit().putBoolean("online", value).apply()

    var onlineToken: String?
        get() = prefs.getString("onlineToken", null)
        set(value) = edit().putString("onlineToken", value).apply()

    var onlineUser: String?
        get() = prefs.getString("onlineUser", null)
        set(value) = edit().putString("onlineUser", value).apply()

    var onlineHost: String?
        get() = prefs.getString("onlineHost", null)
        set(value) = edit().putString("onlineHost", value).apply()

    var permissionsGranted: Boolean
        get() = prefs.getBoolean("granted", false)
        set(value) = edit().putBoolean("granted", value).apply()

    var lastUpdateCheck: Long
        get() = prefs.getLong("updateCheck", 0L)
        set(value) = edit().putLong("updateCheck", value).apply()
}
