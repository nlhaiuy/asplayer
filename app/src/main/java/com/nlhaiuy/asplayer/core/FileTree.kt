package com.nlhaiuy.asplayer.core

/**
 * 大文件作品的文件树整理（ASMRONE / EMOE / 本地共用）：
 * 按作者的文件夹分节，节内版本组按音质序，不再按类型把全树拍平。
 * 普通作品（几个版本夹、少量图片）整理结果与旧平铺一致。
 */
object FileTree {
    private const val ROOT_SENTINEL = "\u0000root"
    /** 音质序（林原定）：flac > wav > mp3 > opus > m4a > aac，其余最低。 */
    fun qualityOf(fileName: String): Int =
        when (fileName.substringAfterLast('.', "").lowercase()) {
            "flac" -> 7
            "wav", "wave" -> 6
            "mp3" -> 5
            "opus" -> 4
            "m4a" -> 3
            "aac" -> 2
            else -> 1
        }

    private val se = "(?<![a-z])se(?![a-z])|効果音|音效"
    private val withoutEffects = Regex(
        "($se).{0,2}(なし|無し|无し|无|無|off|抜き|カット|少|cut)|(なし|無し|无|無|no|without).{0,2}($se)" +
            "|(?<![a-z])se\\s*cut|無手柄|无手柄|手柄音.{0,2}(なし|无|無)",
        RegexOption.IGNORE_CASE,
    )
    private val withEffects = Regex(
        "($se).{0,2}(あり|有り|有|on|付)|(あり|有り|有|with).{0,2}($se)|手柄音.{0,2}(あり|有)",
        RegexOption.IGNORE_CASE,
    )

    /** 0 有音效，1 没写，2 没音效。 */
    fun effectsRank(path: String): Int = when {
        withoutEffects.containsMatchIn(path) -> 2
        withEffects.containsMatchIn(path) -> 0
        else -> 1
    }

    /** 特典/附赠节：排在主内容之后，不参与音质比较（特典里的 WAV 不能窜到主曲目前面）。 */
    fun isBonusSection(name: String): Boolean =
        listOf("特典", "附赠", "おまけ", "オマケ").any { name.contains(it) }

    private val formatSectionName = Regex(
        """^\d*\s*[._\-：:]?\s*(flac|wav|wave|mp3|opus|m4a|aac)(版|ファイル|フォルダ)?$""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * 节名本身是格式名（mp3/wav/02：wav/01_mp3 等）时返回该格式音质，否则 null。
     * 两节以上是格式名 = 同一内容的格式版本节（如 mp3/wav 两夹内部结构镜像），
     * 节间按音质序；子作品节名不是格式名，仍按作者序，不受影响。
     */
    fun formatSectionQuality(label: String): Int? =
        formatSectionName.matchEntire(label.trim())?.let { qualityOf("x." + it.groupValues[1]) }

    private val embeddedFormat = Regex(
        "(?<![a-z])(flac|wave|wav|mp3|opus|m4a|aac)(?![a-z])",
        RegexOption.IGNORE_CASE,
    )

    /**
     * 节名里嵌了格式词元（01_正篇mp3、02_正篇wav 型）且节内音频组全是该格式时，
     * 返回该格式音质，否则 null。节名含两种格式、或节内格式与节名对不上
     * （子作品节名偶然带 mp3 字样、节内多格式混排）都不算，避免误判子作品节。
     */
    fun embeddedFormatQuality(label: String, audioGroupQualities: List<Int>): Int? {
        val qualities = embeddedFormat.findAll(label)
            .map { qualityOf("x." + it.groupValues[1]) }
            .distinct().toList()
        if (qualities.size != 1) return null
        return qualities.single().takeIf { q ->
            audioGroupQualities.isNotEmpty() && audioGroupQualities.all { it == q }
        }
    }

    /**
     * 同一文件夹内多格式混排的拆组判定：同名（去扩展名）多格式的曲目占多数，
     * 才判定为版本混排（如根目录 6 首每首 mp3+wav 同名），按格式拆组；
     * 不同曲目真混格式（同名覆盖率低）返回 null，保持一组不打散曲序。
     * 返回格式（小写扩展名）到下标列表，按音质序排。
     */
    fun formatSplit(fileNames: List<String>): Map<String, List<Int>>? {
        if (fileNames.size < 2) return null
        val exts = fileNames.map { it.substringAfterLast('.', "").lowercase() }
        if (exts.distinct().size < 2) return null
        val bases = fileNames.map { it.substringBeforeLast('.').lowercase() }
        val duplicated = bases.indices.groupBy { bases[it] }
            .filterValues { idx -> idx.map { exts[it] }.distinct().size >= 2 }
            .keys
        val covered = bases.count { it in duplicated }
        if (covered * 2 <= fileNames.size) return null
        return fileNames.indices.groupBy { exts[it] }
            .toSortedMap(compareByDescending<String> { qualityOf("x.$it") }.thenBy { it })
    }

    /** 拆组后组路径的格式后缀（如「 · WAV」），与视频组后缀同形。 */
    fun splitSuffix(ext: String): String = " · " + ext.uppercase()

    private val groupSuffix = Regex(
        """\s·\s(?:FLAC|WAV|WAVE|MP3|OPUS|M4A|AAC|视频)$""",
        RegexOption.IGNORE_CASE,
    )

    /** 去掉组路径的格式/视频后缀，还原真实文件夹路径。 */
    fun stripGroupSuffix(path: String): String = groupSuffix.replace(path, "")

    /** 一组音频（一个文件夹的同类文件）参与分节排序的信息。 */
    data class GroupInfo(
        val path: String,
        val quality: Int,
        val effects: Int,
        val video: Boolean = false,
        val count: Int = 0,
    )

    /**
     * 目录里的一节：子作品、版本夹或特典夹。
     * [groupPaths] 是节内版本组路径，已按音质序排好；[label] 是节名（剥掉共同前缀后的一层）。
     */
    data class Section(
        val label: String,
        val bonus: Boolean,
        val groupPaths: List<String>,
        val trackCount: Int,
    )

    private fun segments(path: String): List<String> =
        stripGroupSuffix(path).split('/').filter { it.isNotEmpty() }

    /** 所有路径的共同前缀段数；至少给每条路径留一段，单组时不剥。 */
    private fun commonPrefix(paths: List<List<String>>): Int {
        if (paths.size < 2) return 0
        var n = 0
        while (paths.all { it.size > n + 1 } && paths.map { it[n] }.distinct().size == 1) n++
        return n
    }

    /**
     * 把音频组分节并排序：
     * - 先剥共同前缀（如总集篇主夹），节取剥完后的第一层文件夹；根目录组自成一节。
     * - 节内版本组：音频在前、视频在后，音质序，同格式有音效优先，再自然序。
     * - 节与节：特典/附赠靠后；其余节若有节含多个版本组（子作品型），按作者自然序；
     *   若每节只有一个版本组（版本夹型，如 mp3/wav/SEcut 并列），按该组音质序；
     *   两节以上节名是格式名（mp3/wav 两夹内部镜像）同样是版本节，按音质序，
     *   不因子作品型判定误排作者序；
     *   节名嵌格式词元的版本节（01_正篇mp3/02_正篇wav 与无SE节并列型）有两节以上时，
     *   只把这几节在作者序的原位置间按音质序重排，其余节（无SE节、子作品节）位置不动。
     * 默认播放组 = 第一节的第一个音频组（特典靠后保证不会先播特典）。
     */
    fun sections(groups: List<GroupInfo>): List<Section> {
        if (groups.isEmpty()) return emptyList()
        val segs = groups.map { segments(it.path) }
        val strip = commonPrefix(segs)
        val bySection = LinkedHashMap<String, MutableList<GroupInfo>>()
        groups.forEachIndexed { i, group ->
            val rel = segs[i].drop(strip)
            val label = rel.firstOrNull().orEmpty()
            bySection.getOrPut(label) { mutableListOf() } += group
        }
        val groupOrder = compareBy<GroupInfo> { it.video }
            .thenByDescending { it.quality }
            .thenBy { it.effects }
            .thenComparator { x, y -> Text.naturalOrder.compare(x.path, y.path) }
        val built = bySection.map { (label, members) ->
            val ordered = members.sortedWith(groupOrder)
            Section(
                label = label,
                bonus = isBonusSection(label),
                groupPaths = ordered.map { it.path },
                trackCount = ordered.sumOf { it.count },
            )
        }
        val main = built.filter { !it.bonus }
        val bonus = built.filter { it.bonus }
            .sortedWith { x, y -> Text.naturalOrder.compare(x.label, y.label) }
        val formatSections = main.count { formatSectionQuality(it.label) != null }
        val info = groups.associateBy { it.path }
        val embedded = main.map { section ->
            section to embeddedFormatQuality(
                section.label,
                section.groupPaths.mapNotNull { info[it] }.filter { !it.video }.map { it.quality },
            )
        }
        val mainOrdered = if (main.any { it.groupPaths.size >= 2 } && formatSections < 2 &&
            embedded.count { it.second != null } >= 2
        ) {
            // 格式嵌名版本节与多组节并列：作者序为底，格式节在原位置间按音质序
            // （同音质有音效优先），无SE节等其余节位置不动
            val author = embedded.sortedWith { x, y ->
                Text.naturalOrder.compare(x.first.label, y.first.label)
            }
            val formatOnes = author.filter { it.second != null }
                .sortedWith(
                    compareByDescending<Pair<Section, Int?>> { it.second }
                        .thenBy { effectsRank(it.first.label) },
                )
            var next = 0
            author.map { if (it.second != null) formatOnes[next++].first else it.first }
        } else if (main.any { it.groupPaths.size >= 2 } && formatSections < 2) {
            // 子作品型：节间按作者序，根目录节（label 空）最前
            main.sortedWith { x, y -> Text.naturalOrder.compare(x.label, y.label) }
        } else {
            // 版本夹型：节间按版本组音质序（与节内同一规则）
            main.sortedWith(
                compareBy<Section> { s -> s.groupPaths.all { info[it]?.video == true } }
                    .thenByDescending { s -> s.groupPaths.maxOf { info[it]?.quality ?: 0 } }
                    .thenBy { s -> s.groupPaths.minOf { info[it]?.effects ?: 1 } }
                    .thenComparator { x, y -> Text.naturalOrder.compare(x.label, y.label) },
            )
        }
        return mainOrdered + bonus
    }

    /** 分节后的组路径全序（目录显示序 = 默认播放序）。 */
    fun orderedGroupPaths(groups: List<GroupInfo>): List<String> =
        sections(groups).flatMap { it.groupPaths }

    /** 组在节内的显示名：路径剥共同前缀与节名后剩下的部分；剥完为空用节名，根目录用音频/视频。 */
    fun groupLabel(path: String, sectionLabel: String, video: Boolean = false, allPaths: List<String> = emptyList()): UiText {
        val strip = if (allPaths.isEmpty()) 0 else commonPrefix(allPaths.map { segments(it) })
        var rel = segments(path).drop(strip)
        if (rel.firstOrNull() == sectionLabel && rel.size > 1) rel = rel.drop(1)
        val name = rel.joinToString(" / ")
        return when {
            // 在线视频组的合成路径尾段是内部标记，显示时换成资源文案
            name == "视频" -> UiText.Res(com.nlhaiuy.asplayer.R.string.file_video)
            name.endsWith(" · 视频") -> UiText.Res(
                com.nlhaiuy.asplayer.R.string.file_group_video, listOf(name.removeSuffix(" · 视频")),
            )
            name.isNotEmpty() -> UiText.Raw(name)
            sectionLabel.isNotEmpty() -> UiText.Raw(sectionLabel)
            video -> UiText.Res(com.nlhaiuy.asplayer.R.string.file_video)
            else -> UiText.Res(com.nlhaiuy.asplayer.R.string.file_audio)
        }
    }

    /** 一张图片及其所在文件夹。 */
    data class ImageItem(val folder: String, val name: String, val url: String)

    /** 同一文件夹的一组图片。 */
    data class ImageGroup(val folder: String, val label: UiText, val urls: List<String>)

    /**
     * 图片按文件夹分组：组按文件夹自然序，组内按文件名自然序。
     * 组名取文件夹最后两段（如「手机壁纸 / android_1440x3216」），根目录写「根目录」；
     * 三种分辨率各自成组，不自动合并去重。
     */
    fun imageGroups(items: List<ImageItem>): List<ImageGroup> =
        items.groupBy { it.folder }
            .map { (folder, list) ->
                val raw = segments(folder).takeLast(2).joinToString(" / ")
                val label = if (raw.isEmpty()) UiText.Res(com.nlhaiuy.asplayer.R.string.file_root) else UiText.Raw(raw)
                ImageGroup(
                    folder = folder,
                    label = label,
                    urls = list.sortedWith { x, y -> Text.naturalOrder.compare(x.name, y.name) }.map { it.url },
                )
            }
            .sortedWith { x, y -> Text.naturalOrder.compare(x.folder, y.folder) }

    /** 同一节/文件夹的一组台本与说明。 */
    data class DocGroup(val label: UiText, val docs: List<Extra>)

    /**
     * 台本按节分组：文档路径里出现某个音频节名（如子作品名）就归到那一节，
     * 翻译台本树与主树同名子作品因此合并；其余按所在文件夹最后一段分组。
     * 组按节名自然序（特典/附赠靠后），组内按文件名自然序。
     */
    fun documentGroups(docs: List<Extra>, sectionLabels: Set<String> = emptySet()): List<DocGroup> {
        if (docs.isEmpty()) return emptyList()
        val grouped = docs.groupBy { doc ->
            val segs = segments(doc.folderPath)
            segs.firstOrNull { it in sectionLabels }
                ?: segs.lastOrNull()
                ?: ROOT_SENTINEL
        }
        return grouped.map { (label, list) ->
            DocGroup(
                if (label == ROOT_SENTINEL) UiText.Res(com.nlhaiuy.asplayer.R.string.file_root) else UiText.Raw(label),
                list.sortedWith { x, y -> Text.naturalOrder.compare(x.name, y.name) },
            )
        }.sortedWith(
            compareBy<DocGroup> { isBonusSection((it.label as? UiText.Raw)?.text.orEmpty()) }
                .thenComparator { x, y ->
                    Text.naturalOrder.compare(
                        (x.label as? UiText.Raw)?.text.orEmpty(), (y.label as? UiText.Raw)?.text.orEmpty(),
                    )
                },
        )
    }
}
