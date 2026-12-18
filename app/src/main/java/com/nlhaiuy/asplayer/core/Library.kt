package com.nlhaiuy.asplayer.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
data class Track(
    val uri: String = "",
    @SerialName("file") val fileName: String = "",
    /** 从所选根目录开始的相对路径，用于识别作品编号和区分版本。 */
    @SerialName("path") val folderPath: String = "",
    val title: String = "",
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val genre: String? = null,
    val year: String? = null,
    val composer: String? = null,
    @SerialName("no") val trackNo: Int = 0,
    @SerialName("disc") val discNo: Int = 0,
    @SerialName("duration") val durationMs: Long = 0,
    val size: Long = 0,
    val modified: Long = 0,
    @SerialName("cover") val embeddedCover: String? = null,
    @SerialName("sub") val subtitleUri: String? = null,
    @SerialName("subName") val subtitleName: String? = null,
    /** 章节裁剪（站点单音频带章节时一章一队列项，Media3 ClippingConfiguration）；-1 表示不裁剪。 */
    @Transient val clipStartMs: Long = -1,
    @Transient val clipEndMs: Long = -1,
) {
    /** 队列/播放器里的唯一标识：章节项与整曲同 uri，靠裁剪起点区分。 */
    @Transient val mediaId: String get() = if (clipStartMs >= 0) "$uri#chapter=$clipStartMs" else uri

    @Transient val code: String? get() = WorkCode.find(folderPath) ?: WorkCode.find(fileName) ?: album?.let(WorkCode::find)
    /** 同一编号的各个子目录归为一个作品，没有编号时按目录归类。 */
    @Transient val workKey: String get() = code ?: "dir:$folderPath"

}

@Serializable
enum class ExtraKind { IMAGE, TEXT, SUBTITLE }

/** 作品里的图片、台本和字幕。 */
@Serializable
data class Extra(
    val uri: String = "",
    val name: String = "",
    @SerialName("path") val folderPath: String = "",
    val kind: ExtraKind = ExtraKind.IMAGE,
) {
    @Transient val workKey: String get() = WorkCode.find(folderPath) ?: WorkCode.find(name) ?: "dir:$folderPath"
}

data class Work(
    val key: String,
    val code: String?,
    val folderName: String,
    val tracks: List<Track>,
    val images: List<Extra>,
    val texts: List<Extra>,
    val addedAt: Long,
)

object LibraryBuilder {
    private val order = Comparator<Track> { a, b ->
        var r = Text.naturalOrder.compare(a.folderPath, b.folderPath)
        if (r == 0) r = a.discNo.compareTo(b.discNo)
        // 只有两首都带曲目号时才按曲目号排
        if (r == 0 && a.trackNo > 0 && b.trackNo > 0) r = a.trackNo.compareTo(b.trackNo)
        if (r == 0) r = Text.naturalOrder.compare(a.fileName, b.fileName)
        r
    }

    /** 为缺字幕的曲目匹配：先找同目录，再找同一作品的其他目录。 */
    fun attachSubtitles(tracks: List<Track>, extras: List<Extra>): List<Track> {
        val subtitles = extras.filter { it.kind == ExtraKind.SUBTITLE }
        val byFolder = subtitles.groupBy { it.folderPath }
        val byWork = subtitles.groupBy { it.workKey }
        return tracks.map { track ->
            fun match(candidates: List<Extra>?): Extra? {
                if (candidates.isNullOrEmpty()) return null
                val name = Files.matchSubtitle(track.fileName, candidates.map { it.name }) ?: return null
                return candidates.first { it.name == name }
            }
            val found = match(byFolder[track.folderPath]) ?: match(byWork[track.workKey])
            track.copy(subtitleUri = found?.uri, subtitleName = found?.name)
        }
    }

    fun works(tracks: List<Track>, extras: List<Extra>): List<Work> {
        val extrasByWork = extras.groupBy { it.workKey }
        return tracks.groupBy { it.workKey }.map { (key, list) ->
            val code = list.first().code
            val path = list.first().folderPath
            val segments = path.split('/')
            val name = segments.firstOrNull { code != null && it.contains(code, true) } ?: segments.last()
            val own = extrasByWork[key].orEmpty().sortedWith { a, b -> Text.naturalOrder.compare(a.name, b.name) }
            Work(
                key = key,
                code = code,
                folderName = name,
                tracks = list.sortedWith(order),
                images = own.filter { it.kind == ExtraKind.IMAGE },
                texts = own.filter { it.kind == ExtraKind.TEXT },
                addedAt = list.maxOf { it.modified },
            )
        }.sortedWith { a, b -> Text.naturalOrder.compare(a.folderName, b.folderName) }
    }
}
