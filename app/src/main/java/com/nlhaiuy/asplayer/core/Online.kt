package com.nlhaiuy.asplayer.core
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonElement

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** ASMRONE 上的作品。 */
data class OnlineWork(
    val id: Long,
    val title: String,
    val code: String,
    val circle: String?,
    val voices: List<String>,
    val tags: List<String>,
    val release: String?,
    val downloads: Long,
    val rating: Double,
    val ratingCount: Long,
    val hasSubtitle: Boolean,
    val durationSec: Long,
    /** 其他语言版本：名称与站内编号。 */
    val editions: List<Pair<String, Long>>,
    /** 本人的收听标记：marked / listening / listened / replay / postponed，未标记为 null。 */
    val progress: String? = null,
    /** 显示名到搜索名的对应：标签改过名，搜索仍用站内的原名。 */
    val tagKeys: Map<String, String> = emptyMap(),
    /** 被踩多于被赞的标签，界面上淡色显示并排在后面。 */
    val lowTags: Set<String> = emptySet(),
    /** 分级：general、r15、adult，站内没给就是 null。 */
    val age: String? = null,
    /** 社团、声优、标签在站内的编号，收藏同步用；声优、标签按名字对应。 */
    val circleId: String? = null,
    val voiceIds: Map<String, String> = emptyMap(),
    val tagIds: Map<String, String> = emptyMap(),
    /** 价格（日元，接口 price 字段）；0 是免费，-1 是旧缓存没有此字段（未知，不显示）。 */
    val price: Long = -1,
) {
    /** 界面上显示的分级。 */
    val ageLabel: UiText? get() = when (age?.lowercase()) {
        null, "" -> null
        "general", "all" -> UiText.Res(com.nlhaiuy.asplayer.R.string.age_general)
        "r15" -> UiText.Res(com.nlhaiuy.asplayer.R.string.age_r15)
        "adult", "r18" -> UiText.Res(com.nlhaiuy.asplayer.R.string.age_r18)
        else -> UiText.Raw(age)
    }

}

data class OnlinePage(val works: List<OnlineWork>, val total: Int)

/** 播放列表。系统列表的名字以 __SYS_ 开头。 */
data class OnlinePlaylist(val id: String, val name: String, val count: Int, val coverWork: Long = 0, val description: String = "") {
    /** 应用自己用来同步收藏的私享列表，不给用户看。 */
    val hidden: Boolean get() = FavoriteCodec.shardIndex(name) != null
    val system: Boolean get() = name.startsWith("__SYS_")

    /** “标记”列表是站内的默认收藏夹。 */
    val label: UiText
        get() = when (name) {
            "__SYS_PLAYLIST_MARKED" -> UiText.Res(com.nlhaiuy.asplayer.R.string.playlist_marked)
            "__SYS_PLAYLIST_LIKED" -> UiText.Res(com.nlhaiuy.asplayer.R.string.playlist_liked)
            else -> UiText.Raw(name)
        }
}

/** 一部作品在账号下的状态：收听标记与所在的播放列表。 */
data class OnlineMarks(val progress: String?, val lists: List<Pair<OnlinePlaylist, Boolean>>) {
    /** 我的收藏（站内“标记”列表）。 */
    val favorite: Boolean get() = has("__SYS_PLAYLIST_MARKED")

    /** 我的喜欢。 */
    val liked: Boolean get() = has("__SYS_PLAYLIST_LIKED")

    private fun has(name: String) = lists.any { (list, exist) -> exist && list.name == name }
}

val PROGRESS = listOf(
    "marked" to com.nlhaiuy.asplayer.R.string.progress_marked,
    "listening" to com.nlhaiuy.asplayer.R.string.progress_listening,
    "listened" to com.nlhaiuy.asplayer.R.string.progress_listened,
    "replay" to com.nlhaiuy.asplayer.R.string.progress_replay,
    "postponed" to com.nlhaiuy.asplayer.R.string.progress_postponed,
)

/** 作品的文件树：目录或文件。 */
sealed interface OnlineNode {
    val title: String

    data class Folder(override val title: String, val children: List<OnlineNode>) : OnlineNode

    data class File(
        override val title: String,
        /** audio / image / text / other */
        val kind: String,
        val url: String,
        val size: Long,
        val durationSec: Long,
    ) : OnlineNode

    companion object {
        @Serializable
        private data class NodeDto(
            @Serializable(with = FlexibleStringSerializer::class) val title: String? = null,
            @Serializable(with = FlexibleStringSerializer::class) val type: String? = null,
            // 逐元素解码：一个节点字段异常不拖垮整棵文件树
            val children: List<JsonElement>? = null,
            @Serializable(with = FlexibleStringSerializer::class) val mediaStreamUrl: String? = null,
            @Serializable(with = FlexibleLongSerializer::class) val size: Long = 0,
            @Serializable(with = FlexibleLongSerializer::class) val duration: Long = 0,
        ) {
            fun toNode(): OnlineNode? {
                val name = title?.takeIf { it.isNotBlank() } ?: return null
                return if (type == "folder") {
                    Folder(name, children.orEmpty().mapNotNull { element ->
                        runCatching { AppJson.decodeFromJsonElement(serializer(), element) }
                            .getOrNull()?.toNode()
                    })
                } else {
                    File(name, type ?: "other", mediaStreamUrl ?: return null, size, duration)
                }
            }
        }

        /** tracks 接口返回的文件树 JSON。逐元素解码，单个节点异常不影响其他音频。 */
        fun parse(text: String): List<OnlineNode> {
            val elements = runCatching { AppJson.decodeFromString<List<JsonElement>>(text) }
                .getOrDefault(emptyList())
            return elements.mapNotNull { element ->
                runCatching { AppJson.decodeFromJsonElement(NodeDto.serializer(), element) }
                    .getOrNull()?.toNode()
            }
        }
    }

}

/** 同一目录下的一组音频，作为一个播放队列。 */
data class OnlineGroup(val path: String, val tracks: List<Track>, val video: Boolean = false)

object OnlineTracks {
    /** 文件树里的全部图片（插图、CG 等）及其所在文件夹，目录内按自然顺序。 */
    fun imageItems(nodes: List<OnlineNode>): List<FileTree.ImageItem> {
        val out = ArrayList<FileTree.ImageItem>()
        fun walk(level: List<OnlineNode>, path: String) {
            level.sortedWith { a, b -> Text.naturalOrder.compare(a.title, b.title) }.forEach { node ->
                when (node) {
                    is OnlineNode.Folder -> walk(node.children, if (path.isEmpty()) node.title else "$path/${node.title}")
                    is OnlineNode.File ->
                        if (node.kind == "image" || Files.isImage(node.title)) {
                            out += FileTree.ImageItem(path, node.title, node.url)
                        }
                }
            }
        }
        walk(nodes, "")
        return out
    }

    /** 图片按文件夹分组（壁纸三种分辨率各自成组，不合并）。 */
    fun imageGroups(nodes: List<OnlineNode>): List<FileTree.ImageGroup> =
        FileTree.imageGroups(imageItems(nodes))

    /** 文件树里的全部图片地址（旧平铺，保留给只需地址的调用方）。 */
    fun images(nodes: List<OnlineNode>): List<OnlineNode.File> =
        imageItems(nodes).map { OnlineNode.File(it.name, "image", it.url, 0, 0) }

    /** 文件树里的全部台本/说明（txt/pdf），带所在文件夹，与本地详情同一节。 */
    fun documents(nodes: List<OnlineNode>): List<Extra> {
        val out = ArrayList<Extra>()
        fun walk(level: List<OnlineNode>, path: String) {
            level.sortedWith { a, b -> Text.naturalOrder.compare(a.title, b.title) }.forEach { node ->
                when (node) {
                    is OnlineNode.Folder -> walk(node.children, if (path.isEmpty()) node.title else "$path/${node.title}")
                    is OnlineNode.File ->
                        if (Files.isDocument(node.title)) {
                            out += Extra(node.url, node.title, path, ExtraKind.TEXT)
                        }
                }
            }
        }
        walk(nodes, "")
        return out
    }

    /** 台本/说明文件（旧平铺，保留兼容）。 */
    fun texts(nodes: List<OnlineNode>): List<OnlineNode.File> =
        documents(nodes).map { OnlineNode.File(it.name, "text", it.uri, 0, 0) }

    /** 把文件树整理成按目录分组的曲目，并按同名关联字幕（字幕可在其他文件夹）。 */
    fun groups(work: OnlineWork, nodes: List<OnlineNode>, cover: String): List<OnlineGroup> {
        // 先收集整棵树的字幕（带所在目录）并建索引：同名精确查、双扩展名按曲目名查，
        // 不再每首音频全扫字幕表（大作品 165 首 × 165 字幕）。
        // 优先规则不变：同目录优先，其次其他目录；多个同名时优先路径带中文/字幕字样的。
        // 三元组第三项是收集顺序，同名候选合并时按它还原旧的全扫顺序
        val byName = HashMap<String, MutableList<Triple<String, OnlineNode.File, Int>>>()
        val byFallback = HashMap<String, MutableList<Triple<String, OnlineNode.File, Int>>>()
        var seq = 0
        fun collect(level: List<OnlineNode>, path: String) {
            level.forEach { node ->
                when (node) {
                    is OnlineNode.Folder -> collect(node.children, if (path.isEmpty()) node.title else "$path/${node.title}")
                    is OnlineNode.File -> if (Files.isSubtitle(node.title)) {
                        val entry = Triple(path, node, seq++)
                        byName.getOrPut(node.title.lowercase()) { mutableListOf() } += entry
                        Files.subtitleFallbackKey(node.title)?.let { key ->
                            byFallback.getOrPut(key) { mutableListOf() } += entry
                        }
                    }
                }
            }
        }
        collect(nodes, "")
        fun pick(candidates: List<Triple<String, OnlineNode.File, Int>>): OnlineNode.File? {
            if (candidates.isEmpty()) return null
            val name = candidates.first().second.title
            val same = candidates.filter { it.second.title == name }
            return (same.firstOrNull { (dir, _, _) -> listOf("中", "简", "字幕", "chs", "zh").any { dir.contains(it, true) } }
                ?: same.first()).second
        }
        fun subtitleFor(path: String, audioName: String): OnlineNode.File? {
            val short = Files.base(audioName)
            fun find(sameDirOnly: Boolean): OnlineNode.File? {
                fun filter(list: List<Triple<String, OnlineNode.File, Int>>?) =
                    list.orEmpty().filter { !sameDirOnly || it.first == path }
                // 同名字幕按 vtt、lrc、srt 优先（与 Files.matchSubtitle 同序、同候选序）
                for (e in listOf("vtt", "lrc", "srt", "ass")) {
                    val merged = (filter(byName["$audioName.$e".lowercase()]) +
                        filter(byName["$short.$e".lowercase()])).sortedBy { it.third }
                    pick(merged)?.let { return it }
                }
                return pick(filter(byFallback[short.lowercase()]))
            }
            return find(sameDirOnly = true) ?: find(sameDirOnly = false)
        }
        val result = ArrayList<OnlineGroup>()
        fun visit(level: List<OnlineNode>, path: String) {
            val files = level.filterIsInstance<OnlineNode.File>()
            // 视频：站内标成 video，或扩展名是视频格式且没被标成音频（mp4 既可能是音频也可能是视频）
            fun isAudioFile(f: OnlineNode.File) = f.kind == "audio" && Files.isAudio(f.title)
            fun isVideoFile(f: OnlineNode.File) = !isAudioFile(f) && (f.kind == "video" || Files.isVideo(f.title))
            fun tracksOf(media: List<OnlineNode.File>) = media
                .sortedWith { a, b -> Text.naturalOrder.compare(a.title, b.title) }
                .mapIndexed { index, file ->
                    val subtitle = subtitleFor(path, file.title)
                    Track(
                        uri = file.url,
                        fileName = file.title,
                        folderPath = listOf(work.code, path).filter { it.isNotEmpty() }.joinToString("/"),
                        title = Files.base(file.title),
                        artist = work.voices.joinToString("、").ifEmpty { work.circle },
                        album = work.title,
                        trackNo = index + 1,
                        durationMs = file.durationSec * 1000,
                        size = file.size,
                        embeddedCover = cover,
                        subtitleUri = subtitle?.url,
                        subtitleName = subtitle?.title,
                    )
                }
            val audio = files.filter(::isAudioFile)
            // 同文件夹多格式同名混排（如根目录每首 mp3+wav）按格式拆组，队列不串版；
            // 不同曲目真混格式不拆。拆组路径带格式后缀与同夹其他组区分。
            val split = FileTree.formatSplit(audio.map { it.title })
            if (split == null) {
                val tracks = tracksOf(audio)
                if (tracks.isNotEmpty()) result += OnlineGroup(path, tracks)
            } else {
                split.forEach { (ext, indices) ->
                    result += OnlineGroup(path + FileTree.splitSuffix(ext), tracksOf(indices.map { audio[it] }))
                }
            }
            val videos = tracksOf(files.filter(::isVideoFile))
            if (videos.isNotEmpty()) result += OnlineGroup(if (path.isEmpty()) "视频" else "$path · 视频", videos, video = true)
            level.filterIsInstance<OnlineNode.Folder>().forEach {
                visit(it.children, if (path.isEmpty()) it.title else "$path/${it.title}")
            }
        }
        visit(nodes, "")
        // 按文件树分节排序：节内版本组音质序，子作品节间作者序，特典靠后；
        // 第一组即默认播放组。普通作品与旧全局音质序一致。
        val order = FileTree.orderedGroupPaths(result.map { groupInfo(it) })
        val rank = order.withIndex().associate { (i, path) -> path to i }
        return result.sortedBy { rank[it.path] ?: Int.MAX_VALUE }
    }

    fun groupInfo(group: OnlineGroup): FileTree.GroupInfo = FileTree.GroupInfo(
        path = group.path,
        quality = quality(group),
        effects = effects(group.path),
        video = group.video,
        count = group.tracks.size,
    )

    /** 目录的音质：看里面最好的格式，flac > wav > mp3 > opus > m4a > aac。 */
    fun quality(group: OnlineGroup): Int = group.tracks.maxOf { FileTree.qualityOf(it.fileName) }

    /** 0 有音效，1 没写，2 没音效。 */
    fun effects(path: String): Int = FileTree.effectsRank(path)
}

/** 站内接口/本地存档（历史、队列恢复、Room 列表缓存）共用的作品结构，字段名与接口一致。 */
@Serializable
data class OnlineWorkDto(
    @Serializable(with = FlexibleLongSerializer::class) val id: Long = 0,
    val title: String? = null,
    @SerialName("source_id") val sourceId: String? = null,
    val circle: NameIdDto? = null,
    /** 旧存档/部分接口把社团名放在顶层 name。 */
    val name: String? = null,
    val vas: List<NameIdDto> = emptyList(),
    val tags: List<TagDto> = emptyList(),
    val release: String? = null,
    @SerialName("dl_count") @Serializable(with = FlexibleLongSerializer::class) val downloads: Long = 0,
    @SerialName("rate_average_2dp") @Serializable(with = FlexibleDoubleSerializer::class) val rating: Double = 0.0,
    @SerialName("rate_count") @Serializable(with = FlexibleLongSerializer::class) val ratingCount: Long = 0,
    @SerialName("has_subtitle") @Serializable(with = FlexibleBooleanSerializer::class) val hasSubtitle: Boolean = false,
    @Serializable(with = FlexibleLongSerializer::class) val price: Long = -1,
    @Serializable(with = FlexibleLongSerializer::class) val duration: Long = 0,
    @SerialName("other_language_editions_in_db") val editions: List<EditionDto> = emptyList(),
    val progress: String? = null,
    @SerialName("age_category_string") val ageCategory: String? = null,
    val age: String? = null,
) {
    @Serializable
    data class NameIdDto(
        val name: String? = null,
        @Serializable(with = FlexibleStringSerializer::class) val id: String? = null,
    )

    @Serializable
    data class TagDto(
        val name: String? = null,
        @Serializable(with = FlexibleStringSerializer::class) val id: String? = null,
        @Serializable(with = FlexibleLongSerializer::class) val upvote: Long = 0,
        @Serializable(with = FlexibleLongSerializer::class) val downvote: Long = 0,
    )

    @Serializable
    data class EditionDto(@Serializable(with = FlexibleLongSerializer::class) val id: Long = 0, val lang: String? = null)

    fun toWork(): OnlineWork? {
        if (id <= 0) return null
        val own = sourceId?.takeIf { it.isNotBlank() } ?: "RJ$id"
        // 被踩多于被赞的标签排到最后、淡色显示
        val tagItems = tags.mapNotNull { tag ->
            val key = tag.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Triple(key, key, tag.downvote > tag.upvote)
        }.distinctBy { it.first }.sortedBy { it.third }
        return OnlineWork(
            id = id,
            title = title?.takeIf { it.isNotBlank() } ?: own,
            code = own,
            circle = circle?.name?.takeIf { it.isNotBlank() } ?: name?.takeIf { it.isNotBlank() },
            voices = vas.mapNotNull { it.name?.takeIf { n -> n.isNotBlank() } },
            tags = tagItems.map { it.first },
            release = release?.takeIf { it.isNotBlank() },
            downloads = downloads,
            rating = rating,
            ratingCount = ratingCount,
            hasSubtitle = hasSubtitle,
            durationSec = duration,
            // language_editions 列的是 DLsite 上的全部语言版本，很多在站内并不存在；
            // other_language_editions_in_db 才是站内能打开的
            editions = editions.mapNotNull { e ->
                e.id.takeIf { it > 0 && it != id }?.let { (e.lang?.takeIf { l -> l.isNotBlank() } ?: it.toString()) to it }
            }.distinctBy { it.second },
            progress = progress?.takeIf { it.isNotBlank() },
            tagKeys = tagItems.associate { it.first to it.second },
            lowTags = tagItems.filter { it.third }.map { it.first }.toSet(),
            age = ageCategory?.takeIf { it.isNotBlank() } ?: age?.takeIf { it.isNotBlank() },
            price = price,
            circleId = circle?.id,
            voiceIds = vas.mapNotNull { v -> v.name?.takeIf { it.isNotBlank() }?.let { n -> v.id?.let { n to it } } }.toMap(),
            tagIds = tags.mapNotNull { t -> t.name?.takeIf { it.isNotBlank() }?.let { n -> t.id?.let { n to it } } }.toMap(),
        )
    }

    companion object {
        fun fromWork(w: OnlineWork) = OnlineWorkDto(
            id = w.id,
            title = w.title,
            sourceId = w.code,
            circle = NameIdDto(w.circle, w.circleId),
            vas = w.voices.map { NameIdDto(it, w.voiceIds[it]) },
            tags = w.tags.map { TagDto(it, w.tagIds[it], upvote = 0, downvote = if (it in w.lowTags) 1 else 0) },
            release = w.release,
            downloads = w.downloads,
            rating = w.rating,
            ratingCount = w.ratingCount,
            hasSubtitle = w.hasSubtitle,
            duration = w.durationSec,
            editions = w.editions.map { EditionDto(it.second, it.first) },
            progress = w.progress,
            price = w.price,
            ageCategory = w.age,
        )
    }
}

/** 发现页的筛选条件，拼成站内搜索语法（$rate:4.5$ 等）。 */
data class OnlineFilters(
    val rate: Double? = null,
    val sell: Int? = null,
    val durationMin: Int? = null,
    val age: String? = null,
    val price: PriceRange? = null,
) {
    val count: Int get() = listOfNotNull(rate, sell, durationMin, age, price).size

    fun tokens(): String = (listOfNotNull(
        rate?.let { "\$rate:$it\$" },
        sell?.let { "\$sell:$it\$" },
        durationMin?.let { "\$duration:${it * 60}\$" },
        age?.let { "\$age:$it\$" },
        price?.tokens()?.takeIf { it.isNotEmpty() },
    )).joinToString(" ")

    companion object {
        val RATES = listOf(null, 4.0, 4.5)
        val SELLS = listOf(null, 1000, 5000)
        val DURATIONS = listOf(null, 30, 60)
        val AGES = listOf(null to com.nlhaiuy.asplayer.R.string.filter_unlimited, "general" to com.nlhaiuy.asplayer.R.string.age_general, "r15" to com.nlhaiuy.asplayer.R.string.age_r15, "adult" to com.nlhaiuy.asplayer.R.string.age_r18)
        /** 价格预设（日元）：免费、≤1000、≥1000；更细区间走自定义（芯片行等宽，预设多了标签挤没）。 */
        val PRICES: List<PriceRange?> = listOf(
            null,
            PriceRange(null, 1),
            PriceRange(null, 1001),
            PriceRange(1000, null),
        )
    }
}

/**
 * 价格区间（日元）：[min] 含、[maxExclusive] 不含，与站内语法实测一致——
 * `$price:N$` 是 price ≥ N，`$-price:N$` 是 price < N，两者叠加即区间；
 * 免费是 price = 0，即 maxExclusive = 1。null 表示该侧不限。
 */
data class PriceRange(val min: Int? = null, val maxExclusive: Int? = null) {
    fun tokens(): String = listOfNotNull(
        min?.takeIf { it > 0 }?.let { "\$price:$it\$" },
        maxExclusive?.let { "\$-price:$it\$" },
    ).joinToString(" ")

    companion object {
        /**
         * 自定义输入解析：「500-1500」含两端、「500-」只下限、「-1500」只上限；
         * 上限在内部转成不含（+1）与预设同一语义。不合法返回 null。
         */
        fun parse(text: String): PriceRange? {
            val t = text.trim().replace('－', '-').replace('~', '-').replace('～', '-')
            val parts = t.split('-')
            if (parts.size != 2) return null
            val lo = parts[0].trim().let { if (it.isEmpty()) null else it.toIntOrNull() ?: return null }
            val hi = parts[1].trim().let { if (it.isEmpty()) null else it.toIntOrNull() ?: return null }
            if (lo == null && hi == null) return null
            if (lo != null && lo < 0) return null
            if (hi != null && hi < 0) return null
            if (lo != null && hi != null && hi < lo) return null
            return PriceRange(lo, hi?.plus(1))
        }
    }
}

/** ASMRONE 发现排序：价格有高→低（price）与低→高（price_asc）两向，其余页签固定降序。 */
object OnlineOrders {
    const val PRICE = "price"
    const val PRICE_ASC = "price_asc"

    fun isPrice(order: String?): Boolean = order == PRICE || order == PRICE_ASC

    /** 页签页键：价格两向共用同一页。 */
    fun pageKey(order: String): String = if (order == PRICE_ASC) PRICE else order

    fun togglePrice(order: String): String = if (order == PRICE_ASC) PRICE else PRICE_ASC

    /** 内部排序键 → 接口 order/sort 参数（实测 order=price 两向都按 price 字段排）。 */
    fun apiParams(order: String): Pair<String, String> =
        if (order == PRICE_ASC) PRICE to "asc" else order to "desc"
}

/** 收藏的标签、声优、社团。 */
@Serializable
data class Favorite(val kind: String = "", val name: String = "", val id: String = "") {
    /** 同步用的身份：有编号按编号，没有就按名字。 */
    @Transient val key: String get() = if (id.isNotBlank()) "$kind#$id" else "$kind:$name"
}

/** 站内的标签、声优、社团目录里的一项，用来做联想。 */
data class CatalogItem(val kind: String, val name: String, val count: Long, val id: String = "") {
    /**
     * 构建目录时预存的小写名（审计 10 根治）：联想扫描不再逐项 lowercase。
     * 内存代价：每项多一份小写字符串（约 24B 头 + 每字 1–2B；目录量级
     * 万级、名长个位数时约 1MB 内），换每次按键扫描零分配。
     * 不进 data class 的 equals/hash（派生值，同名必同小写）。
     */
    val lowerName: String = name.lowercase()
}

object OnlineKinds {
    /** 未知类型返回 null（不用 0 哨兵：0 传进 getString 即崩，类型上直接排除）。 */
    @androidx.annotation.StringRes
    fun labelRes(kind: String): Int? = when (kind) {
        "tag" -> com.nlhaiuy.asplayer.R.string.kind_tag
        "va" -> com.nlhaiuy.asplayer.R.string.kind_va
        "circle" -> com.nlhaiuy.asplayer.R.string.kind_circle
        "kw" -> com.nlhaiuy.asplayer.R.string.kind_keyword
        "code" -> com.nlhaiuy.asplayer.R.string.kind_code
        else -> null
    }

    /** 按输入联想：前缀匹配优先，其次包含；同一类型里作品多的在前，每类最多 limit 项。 */
    fun suggest(items: List<CatalogItem>, text: String, limit: Int = 4): List<CatalogItem> {
        val key = text.trim().lowercase()
        if (key.isEmpty()) return emptyList()
        // 一遍扫描：小写名目录构建时已预存（lowerName），按类型分桶，前缀标记随匹配一起存。
        // 分桶保持原序、排序稳定，同键次序与旧三遍扫描一致。
        val buckets = HashMap<String, MutableList<Pair<CatalogItem, Boolean>>>()
        for (item in items) {
            if (item.kind != "tag" && item.kind != "va" && item.kind != "circle") continue
            val lower = item.lowerName
            if (key !in lower) continue
            buckets.getOrPut(item.kind) { mutableListOf() }.add(item to lower.startsWith(key))
        }
        return listOf("tag", "va", "circle").flatMap { kind ->
            buckets[kind].orEmpty()
                .sortedWith(compareBy<Pair<CatalogItem, Boolean>> { !it.second }.thenByDescending { it.first.count })
                .take(limit)
                .map { it.first }
        }
    }
}
