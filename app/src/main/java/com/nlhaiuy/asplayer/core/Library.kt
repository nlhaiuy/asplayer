package com.nlhaiuy.asplayer.core

data class Track(
    val uri: String,
    val fileName: String,
    /** 从所选根目录开始的相对路径，用于识别作品编号和区分版本。 */
    val folderPath: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val genre: String? = null,
    val year: String? = null,
    val composer: String? = null,
    val trackNo: Int = 0,
    val discNo: Int = 0,
    val durationMs: Long = 0,
    val size: Long = 0,
    val modified: Long = 0,
    val embeddedCover: String? = null,
    val subtitleUri: String? = null,
    val subtitleName: String? = null,
) {
    val code: String? get() = WorkCode.find(folderPath) ?: WorkCode.find(fileName) ?: album?.let(WorkCode::find)
    /** 同一编号的各个子目录归为一个作品，没有编号时按目录归类。 */
    val workKey: String get() = code ?: "dir:$folderPath"

    fun toMap(): Map<String, Any?> = mapOf(
        "uri" to uri, "file" to fileName, "path" to folderPath, "title" to title, "artist" to artist,
        "album" to album, "albumArtist" to albumArtist, "genre" to genre, "year" to year,
        "composer" to composer, "no" to trackNo, "disc" to discNo, "duration" to durationMs,
        "size" to size, "modified" to modified, "cover" to embeddedCover, "sub" to subtitleUri,
        "subName" to subtitleName,
    )

    companion object {
        fun fromMap(m: Map<*, *>): Track? {
            return Track(
                uri = m.str("uri") ?: return null,
                fileName = m.str("file") ?: return null,
                folderPath = m.str("path").orEmpty(),
                title = m.str("title") ?: return null,
                artist = m.str("artist"),
                album = m.str("album"),
                albumArtist = m.str("albumArtist"),
                genre = m.str("genre"),
                year = m.str("year"),
                composer = m.str("composer"),
                trackNo = m.long("no").toInt(),
                discNo = m.long("disc").toInt(),
                durationMs = m.long("duration"),
                size = m.long("size"),
                modified = m.long("modified"),
                embeddedCover = m.str("cover"),
                subtitleUri = m.str("sub"),
                subtitleName = m.str("subName"),
            )
        }
    }
}

enum class ExtraKind { IMAGE, TEXT, SUBTITLE }

/** 作品里的图片、台本和字幕。 */
data class Extra(val uri: String, val name: String, val folderPath: String, val kind: ExtraKind) {
    val workKey: String get() = WorkCode.find(folderPath) ?: WorkCode.find(name) ?: "dir:$folderPath"
    fun toMap(): Map<String, Any?> = mapOf("uri" to uri, "name" to name, "path" to folderPath, "kind" to kind.name)

    companion object {
        fun fromMap(m: Map<*, *>): Extra? {
            val kind = ExtraKind.entries.firstOrNull { it.name == m.str("kind") } ?: return null
            return Extra(m.str("uri") ?: return null, m.str("name") ?: return null, m.str("path").orEmpty(), kind)
        }
    }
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
