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
) {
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
            )
        }
    }
}

data class OnlinePage(val works: List<OnlineWork>, val total: Int)

/** 播放列表。系统列表的名字以 __SYS_ 开头。 */
data class OnlinePlaylist(val id: String, val name: String, val count: Int, val coverWork: Long = 0) {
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
data class OnlineGroup(val path: String, val tracks: List<Track>)

object OnlineTracks {
    /** 把文件树整理成按目录分组的曲目，并按同名关联字幕。 */
    fun groups(work: OnlineWork, nodes: List<OnlineNode>, cover: String): List<OnlineGroup> {
        val result = ArrayList<OnlineGroup>()
        fun visit(level: List<OnlineNode>, path: String) {
            val files = level.filterIsInstance<OnlineNode.File>()
            val subtitles = files.filter { Files.isSubtitle(it.title) }
            val tracks = files.filter { it.kind == "audio" && Files.isAudio(it.title) }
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
            if (tracks.isNotEmpty()) result += OnlineGroup(path, tracks)
            level.filterIsInstance<OnlineNode.Folder>().forEach {
                visit(it.children, if (path.isEmpty()) it.title else "$path/${it.title}")
            }
        }
        visit(nodes, "")
        // 01_mp3、02_wav……按目录名排，默认先播最前面的版本
        return result.sortedWith { x, y -> Text.naturalOrder.compare(x.path, y.path) }
    }
}

/** 转成与站内接口相同的结构，便于存进历史记录后再用 fromMap 读出。 */
fun OnlineWork.toMap(): Map<String, Any?> = mapOf(
    "id" to id,
    "title" to title,
    "source_id" to code,
    "circle" to mapOf("name" to circle),
    "vas" to voices.map { mapOf("name" to it) },
    "tags" to tags.map { mapOf("name" to it, "upvote" to 0, "downvote" to if (it in lowTags) 1 else 0) },
    "release" to release,
    "dl_count" to downloads,
    "rate_average_2dp" to rating,
    "rate_count" to ratingCount,
    "has_subtitle" to hasSubtitle,
    "duration" to durationSec,
    "other_language_editions_in_db" to editions.map { mapOf("id" to it.second, "lang" to it.first) },
)

/** 发现页的筛选条件，拼成站内搜索语法（$rate:4.5$ 等）。 */
data class OnlineFilters(
    val rate: Double? = null,
    val sell: Int? = null,
    val durationMin: Int? = null,
    val age: String? = null,
    /** 指定包含或排除的标签、声优、社团。 */
    val chips: List<OnlineToken> = emptyList(),
) {
    val count: Int get() = listOfNotNull(rate, sell, durationMin, age).size + chips.size

    fun tokens(): String = (chips.map { it.syntax } + listOfNotNull(
        rate?.let { "\$rate:$it\$" },
        sell?.let { "\$sell:$it\$" },
        durationMin?.let { "\$duration:${it * 60}\$" },
        age?.let { "\$age:$it\$" },
    )).joinToString(" ")

    companion object {
        val RATES = listOf(null, 4.0, 4.5, 4.8)
        val SELLS = listOf(null, 100, 500, 1000, 5000)
        val DURATIONS = listOf(null, 30, 60, 120, 240)
        val AGES = listOf(null to "不限", "general" to "全年龄", "r15" to "R15", "adult" to "R18")
    }
}

/** 站内搜索语法里的一个条件：$tag:名称$，排除时是 $-tag:名称$。kind 为 tag、va、circle。 */
data class OnlineToken(val kind: String, val name: String, val exclude: Boolean = false) {
    val syntax: String get() = "\$${if (exclude) "-" else ""}$kind:$name\$"
}

/** 收藏的标签、声优、社团。 */
data class Favorite(val kind: String, val name: String)

/** 站内的标签、声优、社团目录里的一项，用来做联想。 */
data class CatalogItem(val kind: String, val name: String, val count: Long)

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
