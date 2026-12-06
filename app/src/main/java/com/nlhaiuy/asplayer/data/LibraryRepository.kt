package com.nlhaiuy.asplayer.data

import android.content.Context
import com.nlhaiuy.asplayer.core.Extra
import com.nlhaiuy.asplayer.core.Json
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.core.list
import com.nlhaiuy.asplayer.core.obj
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

data class Snapshot(val tracks: List<Track> = emptyList(), val extras: List<Extra> = emptyList()) {
    val byUri: Map<String, Track> by lazy { tracks.associateBy { it.uri } }
}

/** 界面和播放服务共享的资料库缓存。load / save 须在后台线程调用。 */
object LibraryRepository {
    val snapshot = MutableStateFlow(Snapshot())

    /** 正在播放或排队的在线曲目，不写入资料库。 */
    private val online = java.util.concurrent.ConcurrentHashMap<String, Track>()

    fun register(tracks: List<Track>) = tracks.forEach { online[it.uri] = it }

    fun find(uri: String): Track? = snapshot.value.byUri[uri] ?: online[uri]
    private var loaded = false

    private fun file(context: Context) = File(context.filesDir, "library.json")

    @Synchronized
    fun load(context: Context): Snapshot {
        if (loaded) return snapshot.value
        val result = runCatching {
            val root = Json.parse(file(context).readText()).obj()!!
            Snapshot(
                root["tracks"].list().mapNotNull { it.obj()?.let(Track::fromMap) },
                root["extras"].list().mapNotNull { it.obj()?.let(Extra::fromMap) },
            )
        }.getOrDefault(Snapshot())
        loaded = true
        snapshot.value = result
        return result
    }

    @Synchronized
    fun save(context: Context, value: Snapshot) {
        loaded = true
        snapshot.value = value
        runCatching {
            val text = Json.write(
                mapOf("tracks" to value.tracks.map { it.toMap() }, "extras" to value.extras.map { it.toMap() })
            )
            // 先写临时文件，避免中途被杀导致缓存损坏
            val temp = File(context.filesDir, "library.tmp")
            temp.writeText(text)
            temp.renameTo(file(context))
        }
    }
}
