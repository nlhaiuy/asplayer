package com.nlhaiuy.asplayer.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * asmr.emoe.top（EMOE）解析，2026-12-21 实测接口（2026-12-29 起会员制，全部要登录）：
 * 列表 GET /api/works?order=&sort=desc&page=&source=（每页 12），
 * 搜索走网站聚合/高级搜索 GET /api/search?keyword=[{t,d,name}]&isAdvance=1&source=&nsfw=&order=&page=
 * （2026-12-21 前端 app.js + 实测：t 1=模糊关键词、2=声优 id、3=标签 id、4=社团 id、5=番号；
 * 标签「姐妹」id=268 普通词 361 条、高级标签条件 91 条；$tag:姐妹$ 语法返回 0，不用），
 * 候选 GET /api/tags、/api/vas、/api/circles 返回 [{id,name,count}]（声优 id 是 uuid 字符串），
 * 详情 GET /api/work/{id}，曲目树 GET /api/tracks/{id}。id 即 RJ 数字部分。
 * 来源筛选：all 全部 / local 本地 / asmr18 / asmr-one（source=online 与 asmr18 等价，librarySource 回 asmr18）。
 * 音轨来源抽查 32 部 612 轨只有两类：source=asmr-one 普通文件直链
 * （raw/fast/large.kiko-play-niptan.one，带 size/ext），source=online（hash asmr18-*）
 * HLS 分轨端点 /api/online/hls/{id}/{序号}（无 .m3u8 后缀，播放要显式给 HLS mime；
 * 分片在 cdn3.cloudintech.net）。文件夹层级在 folder 节点与音轨 subtitle 路径里。
 */
object Emoe {
    const val BASE = "https://asmr.emoe.top"
    const val PAGE_SIZE = 12

    /** 来源筛选：key 是接口 source 参数。 */
    val sourceFilters = listOf(
        SiteTab("all", com.nlhaiuy.asplayer.R.string.tab_all),
        SiteTab("local", com.nlhaiuy.asplayer.R.string.tab_local),
        SiteTab("asmr18", com.nlhaiuy.asplayer.R.string.tab_asmr18),
        SiteTab("asmr-one", com.nlhaiuy.asplayer.R.string.tab_asmr_one),
    )

    /** 年龄分级筛选：key 是接口 nsfw 参数（实测 0/缺省=全部、1=全年龄、2=R18）。 */
    val ageFilters = listOf(
        SiteTab("0", com.nlhaiuy.asplayer.R.string.filter_unlimited),
        SiteTab("1", com.nlhaiuy.asplayer.R.string.age_general),
        SiteTab("2", com.nlhaiuy.asplayer.R.string.age_r18),
    )

    /** 番号：百万以下旧作是 6 位（RJ246205），百万以上 8 位（RJ01463029）；补错位图床封面 404。 */
    fun code(id: Long): String = "RJ" + id.toString().padStart(if (id < 1_000_000) 6 else 8, '0')

    /**
     * 只看有字幕的 lyric 参数：不区分 AI/本地，ai_local 是两者并集
     * （2026-12-21 实测 1575 条；lyric_status 空=无、local/ai/ai_local=有）。关掉发空串，与网站前端一致。
     */
    fun lyricParam(subtitleOnly: Boolean): String = if (subtitleOnly) "ai_local" else ""

    /** 高级搜索一个条件：[t] 类型，[d] 值（标签/社团是数字 id，声优是 uuid，关键词/番号是文字），[name] 显示名。 */
    data class Condition(val t: Int, val d: String, val name: String)

    private val codePattern = Regex("(?i)^RJ\\d{6,8}$")

    /** 手打词是番号（RJ+6~8 位数字）还是模糊关键词。 */
    fun isCode(word: String): Boolean = codePattern.matches(word.trim())

    /**
     * 搜索框文本（芯片 + 手打词）转高级搜索条件：标签/声优/社团芯片带站内 id 用 id 条件，
     * 没带 id 的（详情没给 id、标签收藏带入）退回模糊关键词；手打番号走番号条件，其余模糊关键词。
     * 多个条件网站按交集（AND）查。
     */
    fun conditions(text: String): List<Condition> = SearchSyntax.parse(text).mapNotNull { term ->
        if (term.exclude) return@mapNotNull null
        when (term.kind) {
            "tag" -> term.id?.let { Condition(3, it, term.value) } ?: Condition(1, term.value, term.value)
            "va" -> term.id?.let { Condition(2, it, term.value) } ?: Condition(1, term.value, term.value)
            "circle" -> term.id?.let { Condition(4, it, term.value) } ?: Condition(1, term.value, term.value)
            "code" -> Condition(5, term.value.uppercase(), term.value.uppercase())
            "kw" -> if (isCode(term.value)) Condition(5, term.value.uppercase(), term.value.uppercase())
                else Condition(1, term.value, term.value)
            else -> if (isCode(term.value)) Condition(5, term.value.uppercase(), term.value.uppercase())
                else Condition(1, term.value, term.value)
        }
    }.distinct()

    /** 旧分类页路径（tag/268、va/<uuid>、circle/45637）转搜索框芯片文本；认不出返回 null。 */
    fun termToken(path: String, label: String): String? {
        val kind = path.substringBefore('/')
        val id = path.substringAfter('/', "")
        if (kind !in setOf("tag", "va", "circle") || id.isEmpty()) return null
        return SearchSyntax.token(kind, label, id.takeIf { it != label })
    }

    /** 高级搜索 keyword 参数：JSON 数组字符串，标签/社团 id 发数字，其余发字符串（照网站前端形状）。 */
    fun advanceKeyword(conditions: List<Condition>): String = buildJsonArray {
        conditions.forEach { c ->
            add(buildJsonObject {
                put("t", c.t)
                val numeric = if (c.t == 3 || c.t == 4) c.d.toLongOrNull() else null
                if (numeric != null) put("d", numeric) else put("d", c.d)
                put("name", c.name)
            })
        }
    }.toString()

    /** 候选列表一项（/api/tags 等）：id 数字或 uuid 都转字符串存。 */
    fun parseCatalog(kind: String, root: JsonElement?): List<CatalogItem> =
        (root as? JsonArray).orEmpty().mapNotNull { entry ->
            val o = entry as? JsonObject ?: return@mapNotNull null
            val name = o.str("name") ?: return@mapNotNull null
            val id = (o["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            CatalogItem(kind, name, o.long("count") ?: 0, id)
        }

    /**
     * 封面候选：EMOE 接口优先 → DLsite 图床回退。
     * 接口字段 mainCoverUrl/samCoverUrl/thumbnailCoverUrl（Kikoeru 同形），
     * 没给字段就拼接口封面端点 /api/cover/{id}?type=main；同源地址带令牌
     * （会员制匿名 401，见 mediaUrl）。图床回退：本号 → original_work_id
     * （原版）→ relatedWorks 首个其他版本，译版（如繁中版 RJ01729144）
     * 本号图床 404 时靠原版号（RJ01477152）。
     */
    fun coverUrls(o: JsonObject, id: Long, token: String? = null): List<String> {
        val api = listOf("mainCoverUrl", "samCoverUrl", "thumbnailCoverUrl")
            .mapNotNull { o.str(it) }
            .ifEmpty { listOf("$BASE/api/cover/$id?type=main") }
            .map { mediaUrl(absolute(it), token) }
        val ids = mutableListOf(id)
        o.long("original_work_id")?.takeIf { it > 0 }?.let { ids += it }
        o.arr("relatedWorks").firstNotNullOfOrNull { (it as? JsonObject)?.long("id")?.takeIf { r -> r > 0 && r != id } }
            ?.let { ids += it }
        return (api + ids.distinct().map { WorkCode.coverUrl(code(it)) }).distinct()
    }

    /** 来源值转界面标签；未知来源原样显示，不吞。 */
    fun sourceLabel(source: String?): UiText? = when (source) {
        null, "", "all" -> null
        "asmr-one" -> UiText.Raw("ASMRONE")
        "online", "asmr18" -> UiText.Raw("ASMR18")
        "local" -> UiText.Res(com.nlhaiuy.asplayer.R.string.tab_local)
        else -> UiText.Raw(source)
    }

    fun parsePage(root: JsonObject, source: String? = null, token: String? = null, resolve: (UiText?) -> String? = { (it as? UiText.Raw)?.text }): SitePage {
        val works = root.arr("works").mapNotNull { (it as? JsonObject)?.let { o -> post(o, source, token, resolve) } }
        val pagination = root["pagination"] as? JsonObject
        val page = pagination?.int("currentPage") ?: 1
        val total = pagination?.int("totalCount") ?: works.size
        // review 等接口每页条数可能与作品列表不同，接口给了 pageSize 就按它算还有没有下一页
        val pageSize = pagination?.int("pageSize")?.takeIf { it > 0 } ?: PAGE_SIZE
        return SitePage(works, page * pageSize < total)
    }

    fun post(o: JsonObject, source: String? = null, token: String? = null, resolve: (UiText?) -> String? = { (it as? UiText.Raw)?.text }): SitePost? {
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
            cover = coverUrls(o, id, token).first(),
            coverFallbacks = coverUrls(o, id, token).drop(1),
            adult = (o["nsfw"] as? JsonPrimitive)?.booleanOrNull ?: false,
            source = resolve(sourceLabel(source)),
            rating = o.double("rate_average_2dp") ?: 0.0,
            ratingCount = o.long("rate_count") ?: 0,
            downloads = o.long("dl_count") ?: 0,
            price = o.long("price"),
            durationSec = (o["memo"] as? JsonObject)?.long("totalDuration") ?: 0,
            hasSubtitle = !o.str("lyric_status").isNullOrEmpty(),
            tags = tags,
            // 登录后列表/review 作品带本人收听标记（progress），没带就是未标记
            progress = o.str("progress")?.takeIf { it in PROGRESS_KEYS },
        )
    }

    /** 收听标记五档，与 ASMRONE 的 PROGRESS 同一套 key。 */
    val PROGRESS_KEYS = setOf("marked", "listening", "listened", "replay", "postponed")

    /** 接口错误文案（{"error":"用户名或密码错误."}），没有就是 null。 */
    fun errorOf(root: JsonObject?): String? = root?.str("error")

    /** 登录成功的结果：令牌与用户名。 */
    data class Login(val token: String, val name: String)

    /**
     * POST /api/auth/me 的响应：成功带 token 与 user.name（Kikoeru 标准，与 ASMRONE 同形）；
     * 失败只有 error，返回 null，文案用 [errorOf] 取。
     */
    fun parseLogin(root: JsonObject, fallbackName: String): Login? {
        val user = root["user"] as? JsonObject
        // 会员制后游客身份一律拒绝（与站内 member-login.js 同判定），旧游客令牌不算登录
        if (root.str("role") == "guest" || user?.str("group") == "guest" ||
            (root["guest"] as? JsonPrimitive)?.booleanOrNull == true
        ) return null
        val token = root.str("token") ?: user?.str("token") ?: return null
        val name = user?.str("name") ?: root.str("name") ?: fallbackName
        return Login(token, name)
    }

    /**
     * GET /api/auth/me 的当前用户：游客返回
     * {"user":{"name":"游客","group":"guest"},"auth":true,"role":"guest","guest":true}，
     * 游客/未登录返回 null，登录用户返回用户名。
     */
    fun parseMe(root: JsonObject): String? {
        val guest = (root["guest"] as? JsonPrimitive)?.booleanOrNull == true ||
            root.str("role") == "guest"
        if (guest) return null
        val user = root["user"] as? JsonObject ?: return null
        if (user.str("group") == "guest") return null
        return user.str("name")
    }

    /**
     * 本人标记列表 GET /api/review?filter=<progress>：works 与作品列表同形，
     * 每部的 progress 以作品自带字段为准，没带就用本次筛选的档位补上。
     */
    fun parseReviews(root: JsonObject, progress: String, token: String? = null): SitePage {
        val page = parsePage(root, token = token)
        return page.copy(items = page.items.map { it.copy(progress = it.progress ?: progress) })
    }

    /**
     * 历史列表 GET /api/histroy：条目是作品本身，或包在 works/histroy 数组里，
     * 个别条目可能把作品包在 work 字段下；只有编号没有标题的条目用 RJ 号作标题保留，
     * 不整条丢掉。游客返回空列表。
     */
    fun parseHistory(root: JsonElement?, token: String? = null): List<SitePost> {
        val entries: List<JsonElement> = when (root) {
            is JsonArray -> root
            is JsonObject -> root.arr("works").ifEmpty { root.arr("histroy") }
                .ifEmpty { root.arr("history") }
            else -> emptyList()
        }
        return entries.mapNotNull { entry ->
            val o = entry as? JsonObject ?: return@mapNotNull null
            val work = (o["work"] as? JsonObject) ?: o
            post(work, token = token) ?: work.long("id")?.takeIf { it > 0 }?.let { id ->
                SitePost(
                    key = "emoe:$id",
                    url = "$BASE/work/$id",
                    title = code(id),
                    code = code(id),
                    cover = coverUrls(work, id, token).first(),
                    coverFallbacks = coverUrls(work, id, token).drop(1),
                )
            }
        }.distinctBy { it.key }
    }

    /** 播放上报体：{work_id, state:{queue:[{title,hash}], index, seconds}}。 */
    fun historyBody(workId: Long, titles: List<String>, index: Int, seconds: Int): JsonObject =
        buildJsonObject {
            put("work_id", workId)
            put("state", buildJsonObject {
                put("queue", buildJsonArray {
                    titles.forEach { t -> add(buildJsonObject { put("title", t); put("hash", t) }) }
                })
                put("index", index.coerceAtLeast(0))
                put("seconds", seconds.coerceAtLeast(0))
            })
        }

    fun detail(work: JsonObject, tracks: JsonArray, fallback: SitePost, token: String? = null, resolve: (UiText?) -> String? = { (it as? UiText.Raw)?.text }): SiteDetail? {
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
        val imageItems = mutableListOf<FileTree.ImageItem>()
        val documents = mutableListOf<Extra>()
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
                        source = resolve(sourceLabel(node.str("source") ?: node.str("directSource"))),
                        folder = dir,
                        durationSec = node.long("duration") ?: 0,
                        size = node.long("size") ?: 0,
                    )
                }
                "image" -> node.str("mediaStreamUrl")?.let {
                    imageItems += FileTree.ImageItem(folder, title, absolute(it))
                }
                else -> {
                    // text 节点混着字幕与台本；pdf 可能标成 other。按扩展名分：
                    // 字幕留给配对，txt/pdf 进文档节，图片兜底，其余才当容器递归
                    val url = node.str("mediaStreamUrl")?.let(::absolute)
                    val dir = folder.ifEmpty { node.str("subtitle").orEmpty() }
                    when {
                        url != null && Files.isSubtitle(title) ->
                            subtitles += (if (dir.isEmpty()) title else "$dir/$title") to url
                        url != null && Files.isDocument(title) ->
                            documents += Extra(url, title, dir, ExtraKind.TEXT)
                        url != null && Files.isImage(title) ->
                            imageItems += FileTree.ImageItem(folder, title, url)
                        else -> node.arr("children").forEach { (it as? JsonObject)?.let { c -> walk(c, folder) } }
                    }
                }
            }
        }
        tracks.forEach { (it as? JsonObject)?.let { n -> walk(n, "") } }
        val subtitlesByFolder = subtitles.groupBy { it.first.substringBeforeLast('/', "") }
        val streams = flat.map { stream ->
            val sub = subtitlesByFolder[stream.folder].orEmpty().firstOrNull { (path, _) ->
                Files.matchSubtitle(stream.label, listOf(path.substringAfterLast('/'))) != null
            }
            if (sub == null) stream else stream.copy(
                subtitleUrl = sub.second,
                subtitleName = sub.first.substringAfterLast('/'),
            )
        }
        // 目录向 ASMRONE 靠齐：去掉来源根目录（asmr18 在线/asmr.one 在线），
        // 两来源同目录合并一组；按文件树分节排序（节内版本组音质序、特典靠后），
        // 组内按标题自然序，不按来源分组乱序（曲目树原序 03 目录在 01 前）。
        val sorted = streams
            .map { stream -> stream.copy(folder = stripSourceRoot(stream.folder)) }
            // 同文件夹多格式同名混排按格式拆组（folder 带格式后缀，队列按 folder 独立）
            .let { list ->
                list.groupBy { it.folder }.flatMap { (folder, group) ->
                    val split = FileTree.formatSplit(group.map { it.label })
                    if (split == null) group else split.flatMap { (ext, indices) ->
                        indices.map { group[it].copy(folder = folder + FileTree.splitSuffix(ext)) }
                    }
                }
            }
            .let { list ->
                val infos = list.groupBy { it.folder }.map { (folder, g) ->
                    FileTree.GroupInfo(
                        path = folder,
                        quality = g.maxOf { FileTree.qualityOf(it.label) },
                        effects = FileTree.effectsRank(folder),
                        count = g.size,
                    )
                }
                val rank = FileTree.orderedGroupPaths(infos).withIndex()
                    .associate { (i, path) -> path to i }
                list.sortedWith(
                    compareBy<SiteStream> { rank[it.folder] ?: Int.MAX_VALUE }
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
            cover = coverUrls(work, id, token).first(),
            coverFallbacks = coverUrls(work, id, token).drop(1).ifEmpty { fallback.coverFallbacks },
            date = work.str("release") ?: fallback.date,
            circles = listOfNotNull(circle?.let {
                SiteTerm(it, SiteQuery.Term("circle/${circleId ?: it}", it))
            }),
            voices = voices.map { (name, vid) -> SiteTerm(name, SiteQuery.Term("va/${vid ?: name}", name)) },
            illustrators = emptyList(),
            series = editions,
            tags = tags.map { (name, tid) -> SiteTerm(name, SiteQuery.Term("tag/${tid ?: name}", name)) },
            images = imageItems.map { mediaUrl(it.url, token) },
            imageGroups = FileTree.imageGroups(imageItems.map { it.copy(folder = stripSourceRoot(it.folder), url = mediaUrl(it.url, token)) }),
            documents = documents.map { it.copy(uri = mediaUrl(it.uri, token), folderPath = stripSourceRoot(it.folderPath)) },
            streams = sorted.map { it.copy(url = mediaUrl(it.url, token), subtitleUrl = it.subtitleUrl?.let { u -> mediaUrl(u, token) }) },
            chapters = emptyList(),
            pageUrl = "$BASE/work/$id",
            downloadUrl = null,
            rating = work.double("rate_average_2dp") ?: fallback.rating,
            ratingCount = work.long("rate_count") ?: fallback.ratingCount,
            downloads = work.long("dl_count") ?: fallback.downloads,
            price = work.long("price") ?: fallback.price,
            durationSec = sorted.sumOf { it.durationSec }.takeIf { it > 0 } ?: fallback.durationSec,
            source = sources.joinToString(" / ").ifEmpty { fallback.source },
        )
    }

    /** 去掉来源根目录（asmr18 在线/asmr.one 在线），两来源同目录合并。 */
    private fun stripSourceRoot(folder: String): String =
        if (folder.substringBefore('/') in setOf("asmr18 在线", "asmr.one 在线")) {
            folder.substringAfter('/', "")
        } else folder

    private fun absolute(path: String): String = if (path.startsWith("http")) path else BASE + path

    /**
     * 同源媒体地址带令牌：会员制后 /api/online/hls、/api/media/stream 等媒体端点
     * 匿名 401，站内靠登录 Cookie 或 ?token=（safe-media-url.js），应用无 Cookie，
     * 统一拼 ?token=。外站直链（asmr-one 图床/文件）不带，令牌不外泄。
     */
    fun mediaUrl(url: String, token: String?): String {
        if (token.isNullOrBlank() || !url.startsWith("$BASE/")) return url
        val clean = url.replace(Regex("([?&])token=[^&]*&?"), "$1").trimEnd('?', '&')
        return clean + (if ('?' in clean) "&" else "?") + "token=" + token
    }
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
