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
 * 列表 GET /api/works?order=&sort=desc&page=&source=（每页 12），搜索 GET /api/search?keyword=&order=&page=&source=，
 * 详情 GET /api/work/{id}，曲目树 GET /api/tracks/{id}。id 即 RJ 数字部分。
 * 来源筛选：all 全部 / local 本地 / asmr18 / asmr-one（source=online 与 asmr18 等价，librarySource 回 asmr18）。
 * 音轨来源抽查 32 部 612 轨只有两类：source=asmr-one 普通文件直链
 * （raw/fast/large.kiko-play-niptan.one，带 size/ext），source=online（hash asmr18-*）
 * HLS 分轨端点 /api/online/hls/{id}/{序号}（无 .m3u8 后缀，播放要显式给 HLS mime；
 * 分片在 cdn3.cloudintech.net，匿名可取）。文件夹层级在 folder 节点与音轨 subtitle 路径里。
 */
object Emoe {
    const val BASE = "https://asmr.emoe.top"
    const val PAGE_SIZE = 12

    /** 来源筛选：key 是接口 source 参数。 */
    val sourceFilters = listOf(
        SiteTab("all", "全部"),
        SiteTab("local", "本地"),
        SiteTab("asmr18", "asmr18"),
        SiteTab("asmr-one", "asmr.one"),
    )

    fun code(id: Long): String = "RJ" + id.toString().padStart(8, '0')

    /**
     * 封面候选：本号 → original_work_id（原版）→ relatedWorks 首个其他版本。
     * 译版（如繁中版 RJ01729144）本号在 DLsite 图床 404，封面只在原版号
     * （RJ01477152）下；列表与详情字段都有 original_work_id / relatedWorks。
     */
    fun coverUrls(o: JsonObject, id: Long): List<String> {
        val ids = mutableListOf(id)
        o.long("original_work_id")?.takeIf { it > 0 }?.let { ids += it }
        o.arr("relatedWorks").firstNotNullOfOrNull { (it as? JsonObject)?.long("id")?.takeIf { r -> r > 0 && r != id } }
            ?.let { ids += it }
        return ids.distinct().map { WorkCode.coverUrl(code(it)) }
    }

    /** 来源值转界面标签；未知来源原样显示，不吞。 */
    fun sourceLabel(source: String?): String? = when (source) {
        null, "", "all" -> null
        "asmr-one" -> "ASMRONE"
        "online", "asmr18" -> "ASMR18"
        "local" -> "本地"
        else -> source
    }

    fun parsePage(root: JsonObject, source: String? = null): SitePage {
        val works = root.arr("works").mapNotNull { (it as? JsonObject)?.let { o -> post(o, source) } }
        val pagination = root["pagination"] as? JsonObject
        val page = pagination?.int("currentPage") ?: 1
        val total = pagination?.int("totalCount") ?: works.size
        return SitePage(works, page * PAGE_SIZE < total)
    }

    fun post(o: JsonObject, source: String? = null): SitePost? {
        val id = o.long("id") ?: return null
        val title = o.str("title") ?: return null
        val code = code(id)
        val vas = o.arr("vas").mapNotNull { (it as? JsonObject)?.str("name") }
        val tags = o.arr("tags").mapNotNull { (it as? JsonObject)?.str("name") }.distinct()
        return SitePost(
            key = "emoe:$id",
            url = "$BASE/work/$id",
            title = title,
            date = o.str("release").orEmpty(),
            code = code,
            cv = vas.joinToString("、").ifEmpty { null },
            circle = (o["circle"] as? JsonObject)?.str("name") ?: o.str("name"),
            cover = coverUrls(o, id).first(),
            coverFallbacks = coverUrls(o, id).drop(1),
            adult = (o["nsfw"] as? JsonPrimitive)?.booleanOrNull ?: false,
            source = sourceLabel(source),
            rating = o.double("rate_average_2dp") ?: 0.0,
            ratingCount = o.long("rate_count") ?: 0,
            downloads = o.long("dl_count") ?: 0,
            durationSec = (o["memo"] as? JsonObject)?.long("totalDuration") ?: 0,
            hasSubtitle = !o.str("lyric_status").isNullOrEmpty(),
            tags = tags,
        )
    }

    fun detail(work: JsonObject, tracks: JsonArray, fallback: SitePost): SiteDetail? {
        val id = work.long("id") ?: fallback.key.removePrefix("emoe:").toLongOrNull() ?: return null
        val code = code(id)
        val circle = (work["circle"] as? JsonObject)?.str("name") ?: work.str("name")
        val circleId = (work["circle"] as? JsonObject)?.long("id") ?: work.long("circle_id")
        val voices = work.arr("vas").mapNotNull { v ->
            (v as? JsonObject)?.let { o -> o.str("name")?.let { it to o.str("id") } }
        }
        val tags = work.arr("tags").mapNotNull { t ->
            (t as? JsonObject)?.let { o -> o.str("name")?.let { it to o.long("id") } }
        }.distinctBy { it.first }
        val flat = mutableListOf<SiteStream>()
        val images = mutableListOf<String>()
        val subtitles = mutableListOf<Pair<String, String>>() // 路径 -> url
        fun walk(node: JsonObject, folder: String) {
            val type = node.str("type")
            val title = node.str("title").orEmpty()
            when (type) {
                "folder" -> {
                    val path = if (folder.isEmpty()) title else "$folder/$title"
                    node.arr("children").forEach { (it as? JsonObject)?.let { c -> walk(c, path) } }
                }
                "audio" -> {
                    val url = node.str("mediaStreamUrl")?.let(::absolute) ?: return
                    // 文件夹：folder 节点路径优先，没有就用音轨 subtitle 里的路径（Kikoeru 的目录字段）
                    val dir = folder.ifEmpty { node.str("subtitle").orEmpty() }
                    flat += SiteStream(
                        label = title.ifEmpty { "Track ${flat.size + 1}" },
                        url = url,
                        source = sourceLabel(node.str("source") ?: node.str("directSource")),
                        folder = dir,
                        durationSec = node.long("duration") ?: 0,
                        size = node.long("size") ?: 0,
                    )
                }
                "image" -> node.str("mediaStreamUrl")?.let { images += absolute(it) }
                "text" -> node.str("mediaStreamUrl")?.let {
                    val dir = folder.ifEmpty { node.str("subtitle").orEmpty() }
                    subtitles += (if (dir.isEmpty()) title else "$dir/$title") to absolute(it)
                }
                else -> node.arr("children").forEach { (it as? JsonObject)?.let { c -> walk(c, folder) } }
            }
        }
        tracks.forEach { (it as? JsonObject)?.let { n -> walk(n, "") } }
        val streams = flat.map { stream ->
            val sub = subtitles.firstOrNull { (path, _) ->
                Files.matchSubtitle(stream.label, listOf(path.substringAfterLast('/'))) != null &&
                    path.substringBeforeLast('/', "") == stream.folder
            }
            if (sub == null) stream else stream.copy(
                subtitleUrl = sub.second,
                subtitleName = sub.first.substringAfterLast('/'),
            )
        }
        // 目录向 ASMRONE 靠齐：去掉来源根目录（asmr18 在线/asmr.one 在线），
        // 两来源同目录合并一组；组按音质、音效、目录自然序，组内按标题自然序，
        // 不按来源分组乱序（曲目树原序 03 目录在 01 前）。
        val sorted = streams
            .map { stream ->
                val root = stream.folder.substringBefore('/')
                if (root in setOf("asmr18 在线", "asmr.one 在线")) {
                    stream.copy(folder = stream.folder.substringAfter('/', ""))
                } else stream
            }
            .let { list ->
                val quality = list.groupBy { it.folder }.mapValues { (_, g) -> g.maxOf { streamQuality(it.label) } }
                list.sortedWith(
                    compareByDescending<SiteStream> { quality[it.folder] ?: 0 }
                        .thenBy { OnlineTracks.effects(it.folder) }
                        .thenComparator { x, y -> Text.naturalOrder.compare(x.folder, y.folder) }
                        .thenComparator { x, y -> Text.naturalOrder.compare(x.label, y.label) },
                )
            }
        // 其他语言/版本（relatedWorks）作系列栏，点进去按 RJ 号在本分区搜到那一版
        val editions = work.arr("relatedWorks").mapNotNull { r ->
            (r as? JsonObject)?.let { o ->
                val rid = o.long("id") ?: return@let null
                if (rid == id) null else SiteTerm(o.str("name") ?: code(rid), SiteQuery.Search(code(rid)))
            }
        }
        val sources = streams.mapNotNull { it.source }.distinct()
        return SiteDetail(
            title = work.str("title") ?: fallback.title,
            code = code,
            cover = coverUrls(work, id).first(),
            coverFallbacks = coverUrls(work, id).drop(1).ifEmpty { fallback.coverFallbacks },
            date = work.str("release") ?: fallback.date,
            circles = listOfNotNull(circle?.let {
                SiteTerm(it, SiteQuery.Term("circle/${circleId ?: it}", it))
            }),
            voices = voices.map { (name, vid) -> SiteTerm(name, SiteQuery.Term("va/${vid ?: name}", name)) },
            illustrators = emptyList(),
            series = editions,
            tags = tags.map { (name, tid) -> SiteTerm(name, SiteQuery.Term("tag/${tid ?: name}", name)) },
            images = images,
            streams = sorted,
            chapters = emptyList(),
            pageUrl = "$BASE/work/$id",
            downloadUrl = null,
            rating = work.double("rate_average_2dp") ?: fallback.rating,
            ratingCount = work.long("rate_count") ?: fallback.ratingCount,
            downloads = work.long("dl_count") ?: fallback.downloads,
            durationSec = sorted.sumOf { it.durationSec }.takeIf { it > 0 } ?: fallback.durationSec,
            source = sources.joinToString(" / ").ifEmpty { fallback.source },
        )
    }

    /** 目录音质（与 ASMRONE 同序）：flac > wav > mp3 > opus > m4a > aac，无扩展名（HLS）最低。 */
    private fun streamQuality(label: String): Int =
        when (label.substringAfterLast('.', "").lowercase()) {
            "flac" -> 7
            "wav", "wave" -> 6
            "mp3" -> 5
            "opus" -> 4
            "m4a" -> 3
            "aac" -> 2
            else -> 1
        }

    private fun absolute(path: String): String = if (path.startsWith("http")) path else BASE + path
}

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
private fun JsonObject.long(key: String): Long? =
    (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
private fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }
private fun JsonObject.double(key: String): Double? =
    (this[key] as? JsonPrimitive)?.doubleOrNull
private fun JsonObject.arr(key: String): JsonArray = this[key] as? JsonArray ?: JsonArray(emptyList())
