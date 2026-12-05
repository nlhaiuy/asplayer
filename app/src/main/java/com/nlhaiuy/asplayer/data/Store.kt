package com.nlhaiuy.asplayer.data

import android.content.Context
import com.nlhaiuy.asplayer.core.DspSettings
import com.nlhaiuy.asplayer.core.Json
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
    val skipSeconds: Int = 10,
    val resume: Boolean = true,
    val rewindSeconds: Int = 3,
    val keepScreenOn: Boolean = false,
    val lyricSize: Int = 22,
    val autoScan: Boolean = true,
    val onlineInfo: Boolean = true,
    val infoLocale: String = "zh_CN",
    val fadeSeconds: Int = 30,
    val sleepRewind: Boolean = true,
    val shakeExtend: Boolean = false,
)

data class Bookmark(val positionMs: Long, val note: String)

class Store(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("asplayer", Context.MODE_PRIVATE)
    private val positions = app.getSharedPreferences("positions", Context.MODE_PRIVATE)
    private val finished = app.getSharedPreferences("finished", Context.MODE_PRIVATE)
    private val played = app.getSharedPreferences("played", Context.MODE_PRIVATE)

    private fun edit() = prefs.edit()

    var settings: Settings
        get() {
            val d = Settings()
            return Settings(
                theme = ThemeMode.entries.getOrElse(prefs.getInt("theme", 0)) { d.theme },
                hiRes = prefs.getBoolean("hiRes", d.hiRes),
                skipSeconds = prefs.getInt("skip", d.skipSeconds),
                resume = prefs.getBoolean("resume", d.resume),
                rewindSeconds = prefs.getInt("rewind", d.rewindSeconds),
                keepScreenOn = prefs.getBoolean("screenOn", d.keepScreenOn),
                lyricSize = prefs.getInt("lyricSize", d.lyricSize),
                autoScan = prefs.getBoolean("autoScan", d.autoScan),
                onlineInfo = prefs.getBoolean("onlineCovers", d.onlineInfo),
                infoLocale = prefs.getString("infoLocale", d.infoLocale) ?: d.infoLocale,
                fadeSeconds = prefs.getInt("fade", d.fadeSeconds),
                sleepRewind = prefs.getBoolean("sleepRewind", d.sleepRewind),
                shakeExtend = prefs.getBoolean("shake", d.shakeExtend),
            )
        }
        set(v) = edit()
            .putInt("theme", v.theme.ordinal)
            .putBoolean("hiRes", v.hiRes)
            .putInt("skip", v.skipSeconds)
            .putBoolean("resume", v.resume)
            .putInt("rewind", v.rewindSeconds)
            .putBoolean("screenOn", v.keepScreenOn)
            .putInt("lyricSize", v.lyricSize)
            .putBoolean("autoScan", v.autoScan)
            .putBoolean("onlineCovers", v.onlineInfo)
            .putString("infoLocale", v.infoLocale)
            .putInt("fade", v.fadeSeconds)
            .putBoolean("sleepRewind", v.sleepRewind)
            .putBoolean("shake", v.shakeExtend)
            .apply()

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

    var favorites: Set<String>
        get() = prefs.getStringSet("favorites", emptySet()).orEmpty().toSet()
        set(value) = edit().putStringSet("favorites", value).apply()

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

    private fun putOrRemove(prefix: String, key: String, value: String?) =
        edit().apply { if (value == null) remove("$prefix$key") else putString("$prefix$key", value) }.apply()

    fun customCover(workKey: String): String? = prefs.getString("cover:$workKey", null)
    fun saveCustomCover(workKey: String, uri: String?) = putOrRemove("cover:", workKey, uri)

    /** 手动绑定的作品编号。 */
    fun boundCode(workKey: String): String? = prefs.getString("code:$workKey", null)
    fun saveBoundCode(workKey: String, code: String?) = putOrRemove("code:", workKey, code)

    fun bookmarks(uri: String): List<Bookmark> = runCatching {
        Json.parse(prefs.getString("marks:$uri", "[]") ?: "[]").list().mapNotNull { item ->
            item.obj()?.let { Bookmark(it.long("at"), it.str("note").orEmpty()) }
        }
    }.getOrDefault(emptyList())

    fun saveBookmarks(uri: String, marks: List<Bookmark>) = edit().apply {
        if (marks.isEmpty()) remove("marks:$uri")
        else putString("marks:$uri", Json.write(marks.map { mapOf("at" to it.positionMs, "note" to it.note) }))
    }.apply()

    var queue: List<String>
        get() = runCatching {
            Json.parse(prefs.getString("queue", "[]") ?: "[]").list().filterIsInstance<String>()
        }.getOrDefault(emptyList())
        set(value) = edit().putString("queue", Json.write(value)).apply()

    var lastTrack: String?
        get() = prefs.getString("last", null)
        set(value) = edit().putString("last", value).apply()

    var autoUpdate: Boolean
        get() = prefs.getBoolean("autoUpdate", true)
        set(value) = edit().putBoolean("autoUpdate", value).apply()

    var permissionsGranted: Boolean
        get() = prefs.getBoolean("granted", false)
        set(value) = edit().putBoolean("granted", value).apply()

    var lastUpdateCheck: Long
        get() = prefs.getLong("updateCheck", 0L)
        set(value) = edit().putLong("updateCheck", value).apply()
}
