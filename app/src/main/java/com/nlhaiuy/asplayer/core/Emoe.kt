package com.nlhaiuy.asplayer.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * asmr.emoe.top（EMOE）解析，2026-12-21 实测匿名接口：
 * 列表 GET /api/works?order=&sort=desc&page=（每页 12），搜索 GET /api/search?keyword=&order=&page=，
 * 详情 GET /api/work/{id}，曲目树 GET /api/tracks/{id}。id 即 RJ 数字部分。
 * 来源两类：source=asmr-one 给普通文件直链（raw.kiko-play-niptan.one），
 * source=online（hash asmr18-*）给 HLS 分轨端点 /api/online/hls/{id}/{序号}。
 */
object Emoe {
    const val BASE = "https://asmr.emoe.top"
    const val PAGE_SIZE = 12

    fun code(id: Long): String = "RJ" + id.toString().padStart(8, '0')

    /** 来源值转界面标签；未知来源原样显示，不吞。 */
    fun sourceLabel(source: String?): String? = when (source) {
        null, "" -> null
        "asmr-one" -> "ASMRONE"
        "online" -> "ASMR18"
        else -> source
    }

    fun parsePage(root: JsonObject): SitePage {
        val works = root.arr("works").mapNotNull { (it as? JsonObject)?.let(::post) }
        val pagination = root["pagination"] as? JsonObject
        val page = pagination?.int("currentPage") ?: 1
        val total = pagination?.int("totalCount") ?: works.size
        return SitePage(works, page * PAGE_SIZE < total)
    }

    fun post(o: JsonObject): SitePost? {
        val id = o.long("id") ?: return null
        val title = o.str("title") ?: return null
        val code = code(id)
        val vas = o.arr("vas").mapNotNull { (it as? JsonObject)?.str("name") }
        return SitePost(
            key = "emoe:$id",
            url = "$BASE/work/$id",
            title = title,
            date = o.str("release").orEmpty(),
            code = code,
            cv = vas.joinToString("、").ifEmpty { null },
            circle = (o["circle"] as? JsonObject)?.str("name") ?: o.str("name"),
            cover = WorkCode.coverUrl(code),
            adult = (o["nsfw"] as? JsonPrimitive)?.booleanOrNull ?: false,
        )
    }

    fun detail(work: JsonObject, tracks: JsonArray, fallback: SitePost): SiteDetail? {
        val id = work.long("id") ?: fallback.key.removePrefix("emoe:").toLongOrNull() ?: return null
        val code = code(id)
        val circle = (work["circle"] as? JsonObject)?.str("name") ?: work.str("name")
        val voices = work.arr("vas").mapNotNull { (it as? JsonObject)?.str("name") }
        val tags = work.arr("tags").mapNotNull { (it as? JsonObject)?.str("name") }.distinct()
        val flat = mutableListOf<SiteStream>()
        val images = mutableListOf<String>()
        val subtitles = mutableListOf<Pair<String, String>>() // 路径 -> url
        fun walk(node: JsonObject, folder: String) {
            val type = node.str("type")
            val title = node.str("title").orEmpty()
            val path = if (folder.isEmpty()) title else "$folder/$title"
            when (type) {
                "folder" -> node.arr("children").forEach { (it as? JsonObject)?.let { c -> walk(c, path) } }
                "audio" -> {
                    val url = node.str("mediaStreamUrl")?.let(::absolute) ?: return
                    flat += SiteStream(
                        label = path.ifEmpty { "Track ${flat.size + 1}" },
                        url = url,
                        source = sourceLabel(node.str("source") ?: node.str("directSource")),
                    )
                }
                "image" -> node.str("mediaStreamUrl")?.let { images += absolute(it) }
                "text" -> node.str("mediaStreamUrl")?.let { subtitles += path to absolute(it) }
                else -> node.arr("children").forEach { (it as? JsonObject)?.let { c -> walk(c, folder) } }
            }
        }
        tracks.forEach { (it as? JsonObject)?.let { n -> walk(n, "") } }
        val streams = flat.map { stream ->
            val sub = subtitles.firstOrNull { (path, _) ->
                Files.matchSubtitle(stream.label.substringAfterLast('/'), listOf(path.substringAfterLast('/'))) != null &&
                    path.substringBeforeLast('/', "") == stream.label.substringBeforeLast('/', "")
            }
            if (sub == null) stream else stream.copy(
                subtitleUrl = sub.second,
                subtitleName = sub.first.substringAfterLast('/'),
            )
        }
        return SiteDetail(
            title = work.str("title") ?: fallback.title,
            code = code,
            cover = WorkCode.coverUrl(code),
            date = work.str("release") ?: fallback.date,
            circles = listOfNotNull(circle?.let { SiteTerm(it, SiteQuery.Search(it)) }),
            voices = voices.map { SiteTerm(it, SiteQuery.Search(it)) },
            illustrators = emptyList(),
            tags = tags.map { SiteTerm(it, SiteQuery.Search(it)) },
            images = images,
            streams = streams,
            chapters = emptyList(),
            pageUrl = "$BASE/work/$id",
            downloadUrl = null,
        )
    }

    private fun absolute(path: String): String = if (path.startsWith("http")) path else BASE + path
}

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
private fun JsonObject.long(key: String): Long? =
    (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
private fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }
private fun JsonObject.arr(key: String): JsonArray = this[key] as? JsonArray ?: JsonArray(emptyList())
