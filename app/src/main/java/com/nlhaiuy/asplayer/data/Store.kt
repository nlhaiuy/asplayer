package com.nlhaiuy.asplayer.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 悬浮歌词设置；y 为 -1 表示使用默认位置。 */
data class FloatingConfig(
    val enabled: Boolean = false,
    val locked: Boolean = false,
    val textSize: Int = 18,
    val color: Int = 0,
    val y: Int = -1,
)

/** 轻量持久化：设置、资料库缓存、收藏与播放进度。 */
class Store(private val context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("asplayer", Context.MODE_PRIVATE)
    private val positions = context.applicationContext.getSharedPreferences("positions", Context.MODE_PRIVATE)

    // 单独的文件：曲目多时体积大，只在后台线程访问
    private val library by lazy {
        context.applicationContext.getSharedPreferences("library", Context.MODE_PRIVATE)
    }

    var roots: Set<String>
        get() = prefs.getStringSet("roots", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("roots", value).apply()

    var favorites: Set<String>
        get() = prefs.getStringSet("favorites", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("favorites", value).apply()

    var skipSeconds: Int
        get() = prefs.getInt("skip", 10)
        set(value) = prefs.edit().putInt("skip", value).apply()

    var resume: Boolean
        get() = prefs.getBoolean("resume", true)
        set(value) = prefs.edit().putBoolean("resume", value).apply()

    var keepScreenOn: Boolean
        get() = prefs.getBoolean("screenOn", false)
        set(value) = prefs.edit().putBoolean("screenOn", value).apply()

    var lyricSize: Int
        get() = prefs.getInt("lyricSize", 22)
        set(value) = prefs.edit().putInt("lyricSize", value).apply()

    var speed: Float
        get() = prefs.getFloat("speed", 1f)
        set(value) = prefs.edit().putFloat("speed", value).apply()

    var floating: FloatingConfig
        get() = FloatingConfig(
            enabled = prefs.getBoolean("floatOn", false),
            locked = prefs.getBoolean("floatLocked", false),
            textSize = prefs.getInt("floatSize", 18),
            color = prefs.getInt("floatColor", 0),
            y = prefs.getInt("floatY", -1),
        )
        set(value) = prefs.edit()
            .putBoolean("floatOn", value.enabled)
            .putBoolean("floatLocked", value.locked)
            .putInt("floatSize", value.textSize)
            .putInt("floatColor", value.color)
            .putInt("floatY", value.y)
            .apply()

    fun position(uri: String): Long = positions.getLong(uri, 0L)
    fun savePosition(uri: String, ms: Long) = positions.edit().putLong(uri, ms).apply()

    fun lyricOffset(uri: String): Long = prefs.getLong("offset:$uri", 0L)
    fun saveLyricOffset(uri: String, ms: Long) = prefs.edit().putLong("offset:$uri", ms).apply()

    fun manualSubtitle(uri: String): String? = prefs.getString("sub:$uri", null)
    fun saveManualSubtitle(uri: String, subtitle: String) = prefs.edit().putString("sub:$uri", subtitle).apply()

    var queue: List<String>
        get() = runCatching {
            val array = JSONArray(prefs.getString("queue", "[]"))
            List(array.length()) { array.getString(it) }
        }.getOrDefault(emptyList())
        set(value) = prefs.edit().putString("queue", JSONArray(value).toString()).apply()

    var lastTrack: String?
        get() = prefs.getString("last", null)
        set(value) = prefs.edit().putString("last", value).apply()

    var autoScan: Boolean
        get() = prefs.getBoolean("autoScan", true)
        set(value) = prefs.edit().putBoolean("autoScan", value).apply()

    var onlineCovers: Boolean
        get() = prefs.getBoolean("onlineCovers", true)
        set(value) = prefs.edit().putBoolean("onlineCovers", value).apply()

    var autoUpdate: Boolean
        get() = prefs.getBoolean("autoUpdate", true)
        set(value) = prefs.edit().putBoolean("autoUpdate", value).apply()

    var permissionsGranted: Boolean
        get() = prefs.getBoolean("granted", false)
        set(value) = prefs.edit().putBoolean("granted", value).apply()

    var lastUpdateCheck: Long
        get() = prefs.getLong("updateCheck", 0L)
        set(value) = prefs.edit().putLong("updateCheck", value).apply()

    fun albumCover(folderId: String): String? = prefs.getString("cover:$folderId", null)
    fun saveAlbumCover(folderId: String, uri: String?) =
        prefs.edit().apply { if (uri == null) remove("cover:$folderId") else putString("cover:$folderId", uri) }.apply()

    fun withAlbumCovers(list: List<Track>): List<Track> =
        list.map { track -> albumCover(track.folderId)?.let { track.copy(coverUri = it) } ?: track }

    var tracks: List<Track>
        get() = runCatching {
            val array = JSONArray(library.getString("tracks", "[]"))
            List(array.length()) { index ->
                val o = array.getJSONObject(index)
                Track(
                    uri = o.getString("uri"),
                    title = o.getString("title"),
                    folderId = o.getString("folderId"),
                    folderName = o.getString("folderName"),
                    subtitleUri = o.optString("sub").ifEmpty { null },
                    coverUri = o.optString("cover").ifEmpty { null },
                )
            }
        }.getOrDefault(emptyList())
        set(value) {
            val array = JSONArray()
            value.forEach {
                array.put(
                    JSONObject()
                        .put("uri", it.uri)
                        .put("title", it.title)
                        .put("folderId", it.folderId)
                        .put("folderName", it.folderName)
                        .put("sub", it.subtitleUri ?: "")
                        .put("cover", it.coverUri ?: "")
                )
            }
            library.edit().putString("tracks", array.toString()).apply()
            if (prefs.contains("tracks")) prefs.edit().remove("tracks").apply()
        }
}
