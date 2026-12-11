package com.nlhaiuy.asplayer.core

/** asmr.one 上的作品。 */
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
) {
    /** 界面上显示的分级。 */
    val ageLabel: String? get() = when (age?.lowercase()) {
        null, "" -> null
        "general", "all" -> "全年龄"
        "r15" -> "R15"
        "adult", "r18" -> "R18"
        else -> age
    }

    companion object {
        fun fromMap(m: Map<*, *>): OnlineWork? {
            val id = m.long("id").takeIf { it > 0 } ?: return null
            val own = m.str("source_id") ?: "RJ$id"
            // 标签：站内后来把不少名字改成了委婉的说法（如“啊哦淫叫”→“哦吼淫叫”），这里用原名；
            // 被踩多于被赞的排到最后
            val tagItems = m["tags"].list().mapNotNull { it.obj() }.mapNotNull { tag ->
                val key = tag.str("name") ?: return@mapNotNull null
                Triple(key, key, (tag.long("downvote") > tag.long("upvote")))
            }.distinctBy { it.first }.sortedBy { it.third }
            return OnlineWork(
                id = id,
                title = m.str("title") ?: own,
                code = own,
                circle = m["circle"].obj()?.str("name") ?: m.str("name"),
                voices = m["vas"].list().mapNotNull { it.obj()?.str("name") },
                tags = tagItems.map { it.first },
                release = m.str("release"),
                downloads = m.long("dl_count"),
                rating = (m["rate_average_2dp"] as? Number)?.toDouble() ?: 0.0,
                ratingCount = m.long("rate_count"),
                hasSubtitle = m["has_subtitle"] == true,
                durationSec = m.long("duration"),
                // language_editions 列的是 DLsite 上的全部语言版本，很多在站内并不存在；
                // other_language_editions_in_db 才是站内能打开的
                editions = m["other_language_editions_in_db"].list().mapNotNull { edition ->
                    val e = edition.obj() ?: return@mapNotNull null
                    val other = e.long("id")?.takeIf { it != id } ?: return@mapNotNull null
                    (e.str("lang") ?: other.toString()) to other
                }.distinctBy { it.second },
                progress = m.str("progress"),
                tagKeys = tagItems.associate { it.first to it.second },
                lowTags = tagItems.filter { it.third }.map { it.first }.toSet(),
                age = m.str("age_category_string") ?: m.str("age"),
                circleId = m["circle"].obj()?.idString(),
                voiceIds = m["vas"].list().mapNotNull { it.obj() }.mapNotNull { v -> v.str("name")?.let { n -> v.idString()?.let { n to it } } }.toMap(),
                tagIds = m["tags"].list().mapNotNull { it.obj() }.mapNotNull { t -> t.str("name")?.let { n -> t.idString()?.let { n to it } } }.toMap(),
            )
        }
    }
}

data class OnlinePage(val works: List<OnlineWork>, val total: Int)

/** 播放列表。系统列表的名字以 __SYS_ 开头。 */
data class OnlinePlaylist(val id: String, val name: String, val count: Int, val coverWork: Long = 0, val description: String = "") {
    /** 应用自己用来同步收藏的私享列表，不给用户看。 */
    val hidden: Boolean get() = FavoriteCodec.shardIndex(name) != null || RulesCodec.shardIndex(name) != null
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
        fun parse(value: Any?): List<OnlineNode> = value.list().mapNotNull { item ->
            val m = item.obj() ?: return@mapNotNull null
            val title = m.str("title") ?: return@mapNotNull null
            if (m.str("type") == "folder") {
                Folder(title, parse(m["children"]))
            } else {
                File(
                    title,
                    m.str("type") ?: "other",
                    m.str("mediaStreamUrl") ?: return@mapNotNull null,
                    m.long("size"),
                    m.long("duration"),
                )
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

    /** 把文件树整理成按目录分组的曲目，并按同名关联字幕。 */
    fun groups(work: OnlineWork, nodes: List<OnlineNode>, cover: String): List<OnlineGroup> {
        val result = ArrayList<OnlineGroup>()
        fun visit(level: List<OnlineNode>, path: String) {
            val files = level.filterIsInstance<OnlineNode.File>()
            val subtitles = files.filter { Files.isSubtitle(it.title) }
            // 视频：站内标成 video，或扩展名是视频格式且没被标成音频（mp4 既可能是音频也可能是视频）
            fun isAudioFile(f: OnlineNode.File) = f.kind == "audio" && Files.isAudio(f.title)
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
            val tracks = tracksOf(files.filter(::isAudioFile))
            if (tracks.isNotEmpty()) result += OnlineGroup(path, tracks)
            val videos = tracksOf(files.filter(::isVideoFile))
            if (videos.isNotEmpty()) result += OnlineGroup(if (path.isEmpty()) "视频" else "$path · 视频", videos, video = true)
            level.filterIsInstance<OnlineNode.Folder>().forEach {
                visit(it.children, if (path.isEmpty()) it.title else "$path/${it.title}")
            }
        }
        visit(nodes, "")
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

    /** 0 有音效，1 没写，2 没音效。 */
    fun effects(path: String): Int = when {
        withoutEffects.containsMatchIn(path) -> 2
        withEffects.containsMatchIn(path) -> 0
        else -> 1
    }
}

/** 转成与站内接口相同的结构，便于存进历史记录后再用 fromMap 读出。 */
fun OnlineWork.toMap(): Map<String, Any?> = mapOf(
    "id" to id,
    "title" to title,
    "source_id" to code,
    "circle" to mapOf("name" to circle, "id" to circleId),
    "vas" to voices.map { mapOf("name" to it, "id" to voiceIds[it]) },
    "tags" to tags.map { mapOf("name" to it, "id" to tagIds[it], "upvote" to 0, "downvote" to if (it in lowTags) 1 else 0) },
    "release" to release,
    "dl_count" to downloads,
    "rate_average_2dp" to rating,
    "rate_count" to ratingCount,
    "has_subtitle" to hasSubtitle,
    "duration" to durationSec,
    "age_category_string" to age,
    "other_language_editions_in_db" to editions.map { mapOf("id" to it.second, "lang" to it.first) },
)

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
data class Favorite(val kind: String, val name: String, val id: String = "") {
    /** 同步用的身份：有编号按编号，没有就按名字。 */
    val key: String get() = if (id.isNotBlank()) "$kind#$id" else "$kind:$name"
}

/** 站内的标签、声优、社团目录里的一项，用来做联想。 */
data class CatalogItem(val kind: String, val name: String, val count: Long, val id: String = "")

object OnlineKinds {
    fun label(kind: String) = when (kind) {
        "tag" -> "标签"
        "va" -> "声优"
        else -> "社团"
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
