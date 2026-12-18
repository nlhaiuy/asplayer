package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.JpChapter
import com.nlhaiuy.asplayer.core.SiteChapterGroup
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.SitePage
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.SiteQuery
import com.nlhaiuy.asplayer.core.SiteStream
import com.nlhaiuy.asplayer.core.SiteTerm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/**
 * asmr.emoe.top：Kikoeru 的定制分支，和 ASMRONE 并不完全一样（2026-12-18 实测）：
 * 搜索是 /api/search?keyword=（没有 /api/search/{词}），封面 /api/cover/{id}?type=main
 * （带 .jpg 后缀会 400），每页固定 12 部（pageSize 参数无效），没有播放列表接口，
 * 游客身份可直接浏览。音轨树来源混杂：有直连 asmr-one 的文件，也有 asmr18 的
 * HLS 章节分片（mediaStreamUrl 指向站内 /api/online/hls/{id}/{序号}）。
 * 标题与音轨名带站方 AI 中文译文（_ai.title），存 titleAlt 供翻译切换。
 */
class EmoeClient(private val http: Http) {
    companion object {
        const val BASE = "https://asmr.emoe.top"
        const val PAGE_SIZE = 12
    }

    suspend fun list(text: String, order: String, page: Int): SitePage {
        val builder = (if (text.isBlank()) "$BASE/api/works" else "$BASE/api/search")
            .toHttpUrl().newBuilder()
            .addQueryParameter("order", order)
            .addQueryParameter("sort", "desc")
            .addQueryParameter("page", page.toString())
        if (text.isNotBlank()) builder.addQueryParameter("keyword", text)
        val root = getJson(builder.build().toString()) ?: return SitePage(emptyList(), false)
        val works = (root["works"] as? JsonArray).orEmpty()
        val total = (root["pagination"] as? JsonObject)?.get("totalCount")?.jsonPrimitive?.intOrNull ?: 0
        return SitePage(
            works.mapNotNull { (it as? JsonObject)?.let(::post) },
            page * PAGE_SIZE < total,
        )
    }

    suspend fun detail(id: Long): SiteDetail? {
        val w = getJson("$BASE/api/work/$id") ?: return null
        val title = w.str("title") ?: return null
        val tracks = getJsonArray("$BASE/api/tracks/$id")
        val groups = chapterGroups(tracks)
        val chapters = groups.firstOrNull()?.chapters.orEmpty()
        val code = "RJ" + id.toString().padStart(8, '0')
        return SiteDetail(
            title = title,
            titleAlt = (w["_ai"] as? JsonObject)?.str("title"),
            code = code,
            cover = cover(id),
            date = w.str("release").orEmpty(),
            circles = listOfNotNull(w.str("name")?.let { SiteTerm(it, SiteQuery.Search(it)) }),
            voices = w.strings("vaNames").map { SiteTerm(it, SiteQuery.Search(it)) },
            illustrators = emptyList(),
            tags = w.strings("tagNames").map { SiteTerm(it, SiteQuery.Search(it)) },
            images = emptyList(),
            streams = groups.flatMap { g -> g.chapters }.mapNotNull { c -> c.url?.let { SiteStream(c.title, it) } },
            chapters = chapters,
            chapterGroups = if (groups.size > 1) groups else emptyList(),
            pageUrl = "$BASE/work/$id",
            downloadUrl = null,
        )
    }

    /**
     * 音轨树按版本分组：一部作品常有 MP3/WAV × 有/无音效多套重复文件，
     * 不能平铺成一条队列。先按文件夹分，同一文件夹里再按文件名变体前缀
     * （如 "MP3-无音效-01.xxx" 的 "MP3-无音效"）拆；HLS 章节分片自成一组。
     * 排序：有音效在前；同等条件下压缩格式在前、WAV 最后（流播体积太大，
     * 不作默认），默认播放第一组。
     */
    private fun chapterGroups(tracks: JsonArray): List<SiteChapterGroup> {
        data class Node(val path: String, val o: JsonObject)
        val audios = mutableListOf<Node>()
        val subtitles = mutableListOf<Node>()
        fun collect(nodes: JsonArray, path: String) {
            for (node in nodes) {
                val o = node as? JsonObject ?: continue
                when (o.str("type")) {
                    "folder" -> (o["children"] as? JsonArray)?.let {
                        collect(it, if (path.isEmpty()) o.str("title").orEmpty() else "$path/${o.str("title").orEmpty()}")
                    }
                    "audio" -> if (o.str("mediaStreamUrl") != null) audios += Node(path, o)
                    "text" -> subtitles += Node(path, o)
                }
            }
        }
        collect(tracks, "")
        fun subtitleOf(node: Node): String? {
            val title = node.o.str("title") ?: return null
            val base = title.substringBeforeLast('.')
            return subtitles.firstOrNull { it.path == node.path && it.o.str("title") == "$title.vtt" }
                ?.o?.str("mediaStreamUrl")?.let(::absolute)
                ?: subtitles.firstOrNull {
                    it.path == node.path && it.o.str("title")?.substringBeforeLast('.')?.substringBeforeLast('.') == base
                }?.o?.str("mediaStreamUrl")?.let(::absolute)
        }
        fun variantPrefix(title: String): String {
            val base = title.substringBeforeLast('.')
            val m = Regex("""^(.*?)[-_ ]?\d{1,3}(?:[._\- ]|$)""").find(base) ?: return ""
            return m.groupValues[1].trim('-', '_', ' ')
        }
        val byFolder = audios.groupBy { it.path }
        val groups = mutableListOf<SiteChapterGroup>()
        for ((path, nodes) in byFolder) {
            val prefixes = nodes.groupBy { variantPrefix(it.o.str("title").orEmpty()) }
            val split = prefixes.size > 1 && prefixes.values.all { it.size >= 2 }
            val parts = if (split) prefixes.entries.map { (prefix, ns) ->
                (listOf(path, prefix).filter { it.isNotEmpty() }.joinToString(" · ")) to ns
            } else listOf(path to nodes)
            for ((label, ns) in parts) {
                var start = 0
                val chapters = ns.map { node ->
                    val o = node.o
                    val duration = o["duration"]?.jsonPrimitive?.doubleOrNull?.toInt() ?: 0
                    val seekStart = o["seekStart"]?.jsonPrimitive?.doubleOrNull?.toInt()
                    val chapter = JpChapter(
                        title = o.str("title") ?: "音轨",
                        startSeconds = seekStart ?: start,
                        titleAlt = (o["_ai"] as? JsonObject)?.str("title"),
                        url = o.str("mediaStreamUrl")?.let(::absolute),
                        subtitleUrl = subtitleOf(node),
                    )
                    start = (seekStart ?: start) + duration
                    chapter
                }
                groups += SiteChapterGroup(label, chapters)
            }
        }
        fun streamRank(g: SiteChapterGroup): Int {
            val exts = g.chapters.mapNotNull { it.title.substringAfterLast('.', "").lowercase() }.toSet()
            return when {
                exts.any { it in setOf("mp3", "m4a", "aac", "opus", "ogg") } -> 0
                exts.any { it == "flac" } -> 1
                exts.any { it in setOf("wav", "wave") } -> 2
                else -> 0
            }
        }
        fun effectsRank(g: SiteChapterGroup): Int = when {
            g.title.contains("无音效") || g.title.contains("無音效") -> 2
            g.title.contains("有音效") -> 0
            else -> 1
        }
        return groups.sortedWith(compareBy({ effectsRank(it) }, { streamRank(it) }, { it.title }))
    }

    private fun cover(id: Long): String = "$BASE/api/cover/$id?type=main"

    private fun post(o: JsonObject): SitePost? {
        val id = o["id"]?.jsonPrimitive?.longOrNull ?: return null
        val title = o.str("title") ?: return null
        return SitePost(
            key = "emoe:$id",
            url = "$BASE/work/$id",
            title = title,
            titleAlt = (o["_ai"] as? JsonObject)?.str("title"),
            date = o.str("release").orEmpty(),
            code = "RJ" + id.toString().padStart(8, '0'),
            cv = o.strings("vaNames").joinToString("、").ifEmpty { null },
            circle = o.str("name"),
            cover = cover(id),
            adult = o["nsfw"]?.jsonPrimitive?.booleanOrNull ?: false,
        )
    }

    private suspend fun getJson(url: String): JsonObject? =
        getText(url)?.let { runCatching { AppJson.parseToJsonElement(it) as JsonObject }.getOrNull() }

    private suspend fun getJsonArray(url: String): JsonArray =
        getText(url)?.let { runCatching { AppJson.parseToJsonElement(it) as JsonArray }.getOrNull() }
            ?: JsonArray(emptyList())

    private suspend fun getText(url: String): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url)
            .header("Accept", "application/json")
            .header("Referer", "$BASE/")
            .build()
        http.client(10, 30).newCall(request).execute().use { response ->
            if (response.code == 404) return@use null
            if (response.code !in 200..299) throw JapaneseException("网站返回 ${response.code}")
            response.body?.string()
        }
    }

    private fun absolute(path: String): String = if (path.startsWith("http")) path else BASE + path
}

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

private fun JsonObject.strings(key: String): List<String> =
    (this[key] as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }

private fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray(emptyList())
