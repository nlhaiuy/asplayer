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
    /** 站方 AI 中文译文标题（EMOE 的 _ai.title），界面翻译切换用；ASMRONE 没有。 */
    val titleAlt: String? = null,
) {
    /** 界面上显示的分级。 */
    val ageLabel: String? get() = when (age?.lowercase()) {
        null, "" -> null
        "general", "all" -> "全年龄"
        "r15" -> "R15"
        "adult", "r18" -> "R18"
        else -> age
    }

}

data class OnlinePage(val works: List<OnlineWork>, val total: Int)

/** 播放列表。系统列表的名字以 __SYS_ 开头。 */
data class OnlinePlaylist(val id: String, val name: String, val count: Int, val coverWork: Long = 0, val description: String = "") {
    /** 应用自己用来同步收藏的私享列表，不给用户看。 */
    val hidden: Boolean get() = FavoriteCodec.shardIndex(name) != null
    val system: Boolean get() = name.startsWith("__SYS_")

    /** “标记”列表是站内的默认收藏夹。 */
    val label: String
        get() = when (name) {
            "__SYS_PLAYLIST_MARKED" -> "我标记的"
            "__SYS_PLAYLIST_LIKED" -> "我喜欢的"
            else -> name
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
    "marked" to "想听",
    "listening" to "在听",
    "listened" to "听过",
    "replay" to "重听",
    "postponed" to "搁置",
)

/** 页签指示器插值结果：从 [from] 号标签向 [to] 号标签移动 [fraction]。 */
data class TabIndicatorInterpolation(val from: Int, val to: Int, val fraction: Float)

/**
 * 按 Pager 当前页与偏移算指示器插值，索引一律 clamp 到 0..tabCount-1。
 * 滑到末尾（currentPage=末页、偏移为正）或标签数刚切换（发现 4 个/进度 5 个）
 * 而 Pager 页码还停在旧值时，currentPage+offset 会超出标签数，
 * 不 clamp 直接拿去索引 positions 就 ArrayIndexOutOfBounds（v2.0.266 崩溃）。
 */
fun tabIndicatorInterpolation(currentPage: Int, offsetFraction: Float, tabCount: Int): TabIndicatorInterpolation {
    if (tabCount <= 0) return TabIndicatorInterpolation(0, 0, 0f)
    val last = tabCount - 1
    val safeOffset = if (offsetFraction.isNaN()) 0f else offsetFraction
    val pageFloat = (currentPage + safeOffset).coerceIn(0f, last.toFloat())
    val from = pageFloat.toInt().coerceIn(0, last)
    val to = (from + 1).coerceAtMost(last)
    val fraction = if (from >= last) 0f else (pageFloat - from).coerceIn(0f, 1f)
    return TabIndicatorInterpolation(from, to, fraction)
}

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
    /** 文件树里的全部图片（插图、CG 等），目录内按自然顺序。 */
    fun images(nodes: List<OnlineNode>): List<OnlineNode.File> = nodes.sortedWith { a, b -> Text.naturalOrder.compare(a.title, b.title) }
        .flatMap { node ->
            when (node) {
                is OnlineNode.Folder -> images(node.children)
                is OnlineNode.File -> if (node.kind == "image" || Files.isImage(node.title)) listOf(node) else emptyList()
            }
        }

    /** 文件树里的全部台本/说明（.txt），目录内按自然顺序，与本地详情同一节。 */
    fun texts(nodes: List<OnlineNode>): List<OnlineNode.File> = nodes.sortedWith { a, b -> Text.naturalOrder.compare(a.title, b.title) }
        .flatMap { node ->
            when (node) {
                is OnlineNode.Folder -> texts(node.children)
                is OnlineNode.File -> if (Files.isDocument(node.title)) listOf(node) else emptyList()
            }
        }

    /**
     * 文件名里的变体前缀：如 "MP3-无音效-01.xxx" → "MP3-无音效"。
     * 编号段取最后一个（贪婪），不能在 MP3 的 3 处截断成 "MP"。
     * 没有编号段或编号在开头时返回空。
     */
    internal fun variantPrefix(title: String): String {
        val base = title.substringBeforeLast('.')
        val m = Regex("""^(.*\D)[-_ ]?\d{1,3}(?:[._\- ]|$)""").find(base) ?: return ""
        return m.groupValues[1].trim('-', '_', ' ')
    }

    /**
     * 把文件树整理成按目录分组的曲目，并按同名关联字幕。
     * [splitVariants] 时同一目录里再按文件名变体前缀拆组（EMOE 根目录平铺
     * MP3/WAV×有/无音效四套重复文件，不能平铺成一条队列）；
     * [streamFirst] 时排序改为有音效优先、压缩格式优先、WAV 最后（流播体积大，不作默认），
     * 否则保持 ASMRONE 的音质优先。
     */
    fun groups(
        work: OnlineWork,
        nodes: List<OnlineNode>,
        cover: String,
        splitVariants: Boolean = false,
        streamFirst: Boolean = false,
    ): List<OnlineGroup> {
        val result = ArrayList<OnlineGroup>()
        fun visit(level: List<OnlineNode>, path: String) {
            val files = level.filterIsInstance<OnlineNode.File>()
            val subtitles = files.filter { Files.isSubtitle(it.title) }
            // 视频：站内标成 video，或扩展名是视频格式且没被标成音频（mp4 既可能是音频也可能是视频）
            // HLS 章节分片（EMOE）标题没有扩展名，靠 kind 与地址认
            fun isAudioFile(f: OnlineNode.File) =
                f.kind == "audio" && (Files.isAudio(f.title) || '.' !in f.title || "/hls/" in f.url)
            fun isVideoFile(f: OnlineNode.File) = !isAudioFile(f) && (f.kind == "video" || Files.isVideo(f.title))
            fun tracksOf(media: List<OnlineNode.File>) = media
                .sortedWith { a, b -> Text.naturalOrder.compare(a.title, b.title) }
                .mapIndexed { index, file ->
                    val subtitle = subtitles.firstOrNull { it.title.substringBeforeLast('.') == file.title }
                        ?: subtitles.firstOrNull { Files.base(it.title) == Files.base(file.title) }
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
            val audioFiles = files.filter(::isAudioFile)
            val prefixes = if (splitVariants) audioFiles.groupBy { variantPrefix(it.title) } else emptyMap()
            if (prefixes.size > 1 && prefixes.values.all { it.size >= 2 }) {
                prefixes.forEach { (prefix, media) ->
                    val label = listOf(path, prefix).filter { it.isNotEmpty() }.joinToString(" · ")
                    result += OnlineGroup(label, tracksOf(media))
                }
            } else {
                val tracks = tracksOf(audioFiles)
                if (tracks.isNotEmpty()) result += OnlineGroup(path, tracks)
            }
            val videos = tracksOf(files.filter(::isVideoFile))
            if (videos.isNotEmpty()) result += OnlineGroup(if (path.isEmpty()) "视频" else "$path · 视频", videos, video = true)
            level.filterIsInstance<OnlineNode.Folder>().forEach {
                visit(it.children, if (path.isEmpty()) it.title else "$path/${it.title}")
            }
        }
        visit(nodes, "")
        if (streamFirst) {
            // EMOE：有音效在前；同等条件下压缩格式在前、WAV 最后不作默认
            return result.sortedWith(
                compareBy<OnlineGroup> { it.video }
                    .thenBy { effects(it.path) }
                    .thenBy { streamRank(it) }
                    .thenComparator { x, y -> Text.naturalOrder.compare(x.path, y.path) },
            )
        }
        // 音质高的在前；同样音质先有音效、再没标注的、最后没音效；默认先播最前面的版本
        return result.sortedWith(
            // 音频在前、视频在后；默认播放的是最前面的音频版本
            compareBy<OnlineGroup> { it.video }
                .thenByDescending { quality(it) }
                .thenBy { effects(it.path) }
                .thenComparator { x, y -> Text.naturalOrder.compare(x.path, y.path) },
        )
    }

    private val se = "(?<![a-z])se(?![a-z])|効果音|音效|音效"
    private val withoutEffects = Regex("($se).{0,2}(なし|無し|无し|无|無|off|抜き|カット|少)|(なし|無し|无|無|no|without).{0,2}($se)", RegexOption.IGNORE_CASE)
    private val withEffects = Regex("($se).{0,2}(あり|有り|有|on|付)|(あり|有り|有|with).{0,2}($se)", RegexOption.IGNORE_CASE)

    /** 目录的音质：看里面最好的格式，flac > wav > mp3 > opus > m4a > aac。 */
    fun quality(group: OnlineGroup): Int = group.tracks.maxOf {
        when (it.fileName.substringAfterLast('.', "").lowercase()) {
            "flac" -> 7
            "wav", "wave" -> 6
            "mp3" -> 5
            "opus" -> 4
            "m4a" -> 3
            "aac" -> 2
            else -> 1
        }
    }

    /** 流播体积档：0 压缩格式，1 flac，2 wav。 */
    private fun streamRank(group: OnlineGroup): Int {
        val exts = group.tracks.map { it.fileName.substringAfterLast('.', "").lowercase() }.toSet()
        return when {
            exts.any { it in setOf("mp3", "m4a", "aac", "opus", "ogg") } -> 0
            exts.any { it == "flac" } -> 1
            exts.any { it in setOf("wav", "wave") } -> 2
            else -> 0
        }
    }

    /** 0 有音效，1 没写，2 没音效。 */
    fun effects(path: String): Int = when {
        withoutEffects.containsMatchIn(path) -> 2
        withEffects.containsMatchIn(path) -> 0
        else -> 1
    }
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
    @Serializable(with = FlexibleLongSerializer::class) val duration: Long = 0,
    @SerialName("other_language_editions_in_db") val editions: List<EditionDto> = emptyList(),
    val progress: String? = null,
    @SerialName("age_category_string") val ageCategory: String? = null,
    val age: String? = null,
    /** EMOE 的站方 AI 中文译文。 */
    @SerialName("_ai") val ai: AiDto? = null,
) {
    @Serializable
    data class AiDto(val title: String? = null)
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
            titleAlt = ai?.title?.takeIf { it.isNotBlank() && it != title },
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
            ageCategory = w.age,
            ai = w.titleAlt?.let { AiDto(it) },
        )
    }
}

/** 发现页的筛选条件，拼成站内搜索语法（$rate:4.5$ 等）。 */
data class OnlineFilters(
    val rate: Double? = null,
    val sell: Int? = null,
    val durationMin: Int? = null,
    val age: String? = null,
) {
    val count: Int get() = listOfNotNull(rate, sell, durationMin, age).size

    fun tokens(): String = (listOfNotNull(
        rate?.let { "\$rate:$it\$" },
        sell?.let { "\$sell:$it\$" },
        durationMin?.let { "\$duration:${it * 60}\$" },
        age?.let { "\$age:$it\$" },
    )).joinToString(" ")

    companion object {
        val RATES = listOf(null, 4.0, 4.5)
        val SELLS = listOf(null, 1000, 5000)
        val DURATIONS = listOf(null, 30, 60)
        val AGES = listOf(null to "不限", "general" to "全年龄", "r15" to "R15", "adult" to "R18")
    }
}

/** 收藏的标签、声优、社团。 */
@Serializable
data class Favorite(val kind: String = "", val name: String = "", val id: String = "") {
    /** 同步用的身份：有编号按编号，没有就按名字。 */
    @Transient val key: String get() = if (id.isNotBlank()) "$kind#$id" else "$kind:$name"
}

/** 站内的标签、声优、社团目录里的一项，用来做联想。 */
data class CatalogItem(val kind: String, val name: String, val count: Long, val id: String = "")

object OnlineKinds {
    fun label(kind: String) = when (kind) {
        "tag" -> "标签"
        "va" -> "声优"
        "circle" -> "社团"
        else -> ""
    }

    /** 按输入联想：前缀匹配优先，其次包含；同一类型里作品多的在前，每类最多 limit 项。 */
    fun suggest(items: List<CatalogItem>, text: String, limit: Int = 4): List<CatalogItem> {
        val key = text.trim().lowercase()
        if (key.isEmpty()) return emptyList()
        return listOf("tag", "va", "circle").flatMap { kind ->
            items.asSequence()
                .filter { it.kind == kind && it.name.lowercase().contains(key) }
                .sortedWith(compareBy<CatalogItem> { !it.name.lowercase().startsWith(key) }.thenByDescending { it.count })
                .take(limit)
                .toList()
        }
    }
}
