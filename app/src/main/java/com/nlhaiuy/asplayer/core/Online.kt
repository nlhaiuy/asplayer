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
) {
    companion object {
        fun fromMap(m: Map<*, *>): OnlineWork? {
            val id = m.long("id").takeIf { it > 0 } ?: return null
            val own = m.str("source_id") ?: "RJ$id"
            return OnlineWork(
                id = id,
                title = m.str("title") ?: own,
                code = own,
                circle = m["circle"].obj()?.str("name") ?: m.str("name"),
                voices = m["vas"].list().mapNotNull { it.obj()?.str("name") },
                tags = m["tags"].list().mapNotNull { it.obj()?.str("name") },
                release = m.str("release"),
                downloads = m.long("dl_count"),
                rating = (m["rate_average_2dp"] as? Number)?.toDouble() ?: 0.0,
                ratingCount = m.long("rate_count"),
                hasSubtitle = m["has_subtitle"] == true,
                durationSec = m.long("duration"),
                editions = m["language_editions"].list().mapNotNull { edition ->
                    val e = edition.obj() ?: return@mapNotNull null
                    val other = e.str("workno")?.takeIf { it != own }?.filter { it.isDigit() }?.toLongOrNull()
                        ?: return@mapNotNull null
                    (e.str("label") ?: other.toString()) to other
                }.distinctBy { it.second },
            )
        }
    }
}

data class OnlinePage(val works: List<OnlineWork>, val total: Int)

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
