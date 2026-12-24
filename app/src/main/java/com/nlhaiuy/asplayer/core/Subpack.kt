package com.nlhaiuy.asplayer.core

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/**
 * 本地字幕包的纯规则：作品编号提取、音轨匹配、分卷分组、文本编码探测。
 * 与平台无关，单测直接覆盖；导入与索引在 data/SubpackRepository。
 */
object SubpackRules {
    val subtitleExts = setOf("lrc", "srt", "ass", "vtt")
    val archiveExts = setOf("zip", "rar", "7z")

    fun isSubtitleName(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in subtitleExts

    /**
     * 落盘存储名（内容寻址）：原始音轨名可超文件系统单名 255 字节上限
     * （来春屋长日文名实测 ENAMETOOLONG 整包导入失败），且可含路径分隔符
     * 等特殊字符。存储名与原始名解耦：编号+原始名+内容哈希的 SHA-256
     * 定长哈希，只保留字幕扩展名供解析分流；原始名完整存索引
     * （subs.name），音轨匹配不丢信息。
     *
     * 内容进名字是数据安全根源（审计 2）：同一编号+原始名内容变化时
     * 必然换新路径，永不原地覆写。旧命名按来源包区分，在线包 id 固定，
     * 在线字幕更新会覆写与本地包共享的同一文件、悄悄污染本地来源；
     * 内容寻址后同内容同路径（多来源共享去重不变），异内容异路径。
     * 兼容：已落盘旧文件与 DB 里的旧路径不动、继续可读，增量复用
     * （byContent 按内容哈希命中旧路径）照常共享；只有新写入的内容
     * 用新名。删除按路径引用计数，对新旧路径一视同仁。
     */
    fun storageName(code: String, name: String, contentHash: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
            .takeIf { it in subtitleExts } ?: "lrc"
        val key = "$code\n$name\n$contentHash"
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return "$hash.$ext"
    }

    /**
     * 候选文件里可删的那些（纯逻辑）：DB 仍有行引用、或正被进行中的
     * 导入/下载预留（行还没落库）的文件绝不能删，其余可删。
     * 删包、清在线缓存、导入失败回滚、启动孤儿回收共用这一判定，
     * 共享文件只在最后一个引用消失后才被删。
     */
    fun deletablePaths(
        candidates: Collection<String>,
        referenced: Set<String>,
        reserved: Set<String>,
    ): List<String> = candidates.distinct().filter { it !in referenced && it !in reserved }

    /**
     * 本地整包导入的临时包 id（纯逻辑）：导入完成发布前，条目行先挂在
     * 一个负 id 下——packs 表里没有这一行，包列表/徽标/字幕查找的
     * JOIN 自然看不见半成品（审计 4），发布时一个事务插入包行并把
     * 条目改挂到真实 id。负 id 取现有最小 packId 再减一（无行时 -1），
     * 与上次被杀导入残留的临时行不碰撞，残留行启动回收时清掉。
     */
    fun nextTempPackId(minExistingPackId: Long?): Long =
        minOf(-1L, (minExistingPackId ?: 0L) - 1L).coerceAtLeast(Long.MIN_VALUE + 1)

    /**
     * 旧版半成品包判定（纯逻辑，启动回收用）：旧导入先插包行
     * （works=0）、完成才回填部数，中途被杀就留下 works=0 却已有
     * 条目行的本地包。合法空包（导入了但无字幕）没有条目行，
     * 不在此列；在线包逐部累积，works 不作完成标记，不判。
     */
    fun isHalfImportedPack(kind: String, works: Int, rowCount: Int): Boolean =
        kind == "local" && works == 0 && rowCount > 0

    /** 内容哈希（增量导入判定未变条目/内层包用）。 */
    fun contentHash(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /** 导入选择器里列出的压缩包文件（含分卷各卷命名）。 */
    fun isImportableName(name: String): Boolean {
        val lower = name.lowercase()
        return isArchiveName(lower) ||
            Regex(""".*\.(zip|rar|7z)\.\d+$""").matches(lower) ||
            Regex(""".*\.r\d{2}$""").matches(lower) ||
            Regex(""".*\.z\d{2}$""").matches(lower)
    }

    /** 同一作品的一个字幕来源（一个导入包）及其全部字幕文件名。 */
    data class SourceFiles(
        val packId: Long,
        val packName: String,
        val importedAt: Long,
        val names: List<String>,
        /** 来源类别：local 本地包 / online-manual 在线人工 / online-ai 在线AI。 */
        val kind: String = "local",
    )

    /**
     * 多源默认选择：每个来源内先按 [match] 选音轨对应文件，
     * 来源之间取最近导入的（新包优先，旧来源保留可手动切换）。
     * 返回 (来源, 文件名)，全无匹配返回 null。
     */
    fun pickSource(audioName: String, sources: List<SourceFiles>): Pair<SourceFiles, String>? =
        sources.sortedWith(
            compareByDescending<SourceFiles> { it.importedAt }.thenByDescending { it.packId },
        ).firstNotNullOfOrNull { source ->
            match(audioName, source.names)?.let { source to it }
        }

    /** 匹配诊断：包里有没有这部、默认匹配到哪个来源、没匹配上时有哪些候选。 */
    data class Diagnosis(
        val hasWork: Boolean,
        val matchedPack: String?,
        val candidates: List<Pair<SourceFiles, String>>,
    )

    fun diagnose(audioName: String, sources: List<SourceFiles>): Diagnosis {
        val picked = pickSource(audioName, sources)
        return Diagnosis(
            hasWork = sources.isNotEmpty(),
            matchedPack = picked?.first?.packName,
            candidates = if (picked != null) {
                emptyList()
            } else {
                sources.flatMap { source -> source.names.map { source to it } }
            },
        )
    }

    /**
     * libarchive 整包加密原始值的解释：只有 1 表示确有加密条目；
     * 0 表示已确认没有；负值（DONT_KNOW/UNSUPPORTED）表示读条目前
     * 还不知道或格式不支持判定，不能当作加密。加密的最终判定按
     * 条目逐个做（ArchiveEntry.encrypted），整包值只用于条目头
     * 本身加密、读不出条目时的归因。
     */
    fun isEncryptedArchive(raw: Int): Boolean = raw == 1

    /** 压缩包种类，按文件头魔数判定，不信扩展名（社区包常把 rar5/7z 改名 .zip）。 */
    enum class ArchiveKind { ZIP, RAR, SEVEN_ZIP }

    /**
     * 按魔数判定压缩包：zip 的 PK\x03\x04（空包 PK\x05\x06、分卷 PK\x07\x08）、
     * rar 的 "Rar!\x1a\x07"（RAR4 后跟 \x00、RAR5 后跟 \x01\x00）、
     * 7z 的 "7z\xbc\xaf'\x1c"。都不是返回 null。
     * docx/epub 等 zip 容器文档魔数同为 PK，靠 [isDocumentName] 在上层排除。
     */
    fun archiveKind(head: ByteArray): ArchiveKind? {
        fun startsWith(vararg bytes: Int): Boolean =
            head.size >= bytes.size && bytes.indices.all { head[it] == bytes[it].toByte() }
        return when {
            startsWith(0x50, 0x4B, 0x03, 0x04) ||
                startsWith(0x50, 0x4B, 0x05, 0x06) ||
                startsWith(0x50, 0x4B, 0x07, 0x08) -> ArchiveKind.ZIP
            startsWith(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07) -> ArchiveKind.RAR
            startsWith(0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) -> ArchiveKind.SEVEN_ZIP
            else -> null
        }
    }

    /** zip 容器文档（台本 docx 等）：魔数是 zip 但不是字幕包，不递归。 */
    fun isDocumentName(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in
            setOf("docx", "xlsx", "pptx", "epub", "odt", "jar", "apk")

    /**
     * 按内容判定字幕并推断扩展名（扩展名伪装/缺失时用）：
     * WEBVTT 头、ASS 的 [Events]/Dialogue:、srt 的时间轴箭头、lrc 的 [mm:ss] 标签。
     * 不是字幕返回 null。
     */
    fun subtitleKind(head: ByteArray): String? {
        val text = decodeText(head)
        return when {
            text.trimStart().startsWith("WEBVTT") -> "vtt"
            text.contains("[Events]") || text.contains("\nDialogue:") -> "ass"
            Regex("""\d{1,2}:\d{2}:\d{2}[,.]\d{1,3}\s*-->""").containsMatchIn(text) -> "srt"
            Regex("""\[\d{1,3}:\d{2}([.:]\d{1,3})?]""").containsMatchIn(text) -> "lrc"
            else -> null
        }
    }

    /** 内层压缩包（递归解包对象）：zip/rar/7z，含分卷首卷命名。 */
    fun isArchiveName(name: String): Boolean {
        val lower = name.lowercase()
        if (lower.substringAfterLast('.', "") in archiveExts) return true
        // 分卷：xxx.zip.001 / xxx.7z.001 / xxx.part1.rar
        return Regex(""".*\.(zip|7z)\.\d{3}$""").matches(lower) ||
            Regex(""".*\.part\d+\.rar$""").matches(lower)
    }

    /**
     * 从外层文件名或内部路径任一段提取作品编号。
     * 路径里多个编号时取最深一段的（内层包名比外层整合包名更具体），
     * 同段多个取最后一个（与 WorkCode.find 一致）。
     */
    fun codeOf(path: String): String? {
        val segments = path.replace('\\', '/').split('/')
        for (segment in segments.asReversed()) {
            WorkCode.find(segment)?.let { return it }
        }
        return null
    }

    /** 字幕文件名主干：去掉字幕扩展名，再去掉 .wav/.mp3 等音频双扩展名。 */
    fun stem(name: String): String {
        var base = name.substringAfterLast('/').substringAfterLast('\\')
        val ext = base.substringAfterLast('.', "").lowercase()
        if (ext in subtitleExts) base = base.dropLast(ext.length + 1)
        val inner = base.substringAfterLast('.', "").lowercase()
        if (inner in setOf("mp3", "wav", "flac", "m4a", "aac", "ogg", "opus", "wma")) {
            base = base.dropLast(inner.length + 1)
        }
        return base
    }

    private fun normalized(s: String): String =
        s.lowercase().filter { it.isLetterOrDigit() }

    /** 开头轨道号：01 / #1. / TR01_ / 第1章 / 1- 等，取第一个整数。 */
    fun trackNumber(name: String): Int? {
        val head = stem(name).trim()
        val match = Regex("""^(?:#|tr|track|第)?\s*0*(\d{1,3})(?=[\s._\-、．:：)）\]】章话]|$)""", RegexOption.IGNORE_CASE)
            .find(head) ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it > 0 }
    }

    /**
     * 为音轨在同一作品的字幕组里选一份：主干精确 > 规范化相等 > 轨道号相等；
     * 整组只有一份时整部共用。选不到返回 null。
     */
    fun match(audioName: String, subtitleNames: List<String>): String? {
        if (subtitleNames.isEmpty()) return null
        val audioStem = stem(audioName)
        subtitleNames.firstOrNull { stem(it).equals(audioStem, ignoreCase = true) }?.let { return it }
        val target = normalized(audioStem)
        if (target.isNotEmpty()) {
            subtitleNames.firstOrNull { normalized(stem(it)) == target }?.let { return it }
        }
        val number = trackNumber(audioName)
        if (number != null) {
            val byNumber = subtitleNames.filter { trackNumber(it) == number }
            if (byNumber.size == 1) return byNumber.single()
            if (byNumber.isNotEmpty()) {
                // 同号多份：规范化包含关系再分一次，分不出取第一份（顺序由导入决定）
                byNumber.firstOrNull {
                    val n = normalized(stem(it))
                    n.contains(target) || target.contains(n)
                }?.let { return it }
                return byNumber.first()
            }
        }
        if (subtitleNames.size == 1) return subtitleNames.single()
        return null
    }

    /** 分卷信息：[base] 为去掉分卷后缀的主名，[index] 为卷号（从 1 起）。 */
    data class Volume(val base: String, val index: Int)

    /**
     * 识别分卷命名：xxx.zip.001 / xxx.7z.002 / xxx.part1.rar / xxx.rar + xxx.r00。
     * 非分卷返回 null。xxx.rar 本身是首卷（index 1），.r00 起是后续卷。
     */
    fun volumeOf(fileName: String): Volume? {
        val name = fileName.substringAfterLast('/').substringAfterLast('\\')
        Regex("""^(.*\.(?:zip|7z))\.(\d{3})$""", RegexOption.IGNORE_CASE).matchEntire(name)?.let {
            return Volume(it.groupValues[1], it.groupValues[2].toInt())
        }
        Regex("""^(.*)\.part(\d+)\.rar$""", RegexOption.IGNORE_CASE).matchEntire(name)?.let {
            return Volume(it.groupValues[1] + ".rar", it.groupValues[2].toInt())
        }
        Regex("""^(.*)\.r(\d{2})$""", RegexOption.IGNORE_CASE).matchEntire(name)?.let {
            // .r00 是第二卷，.r01 第三卷……
            return Volume(it.groupValues[1] + ".rar", it.groupValues[2].toInt() + 2)
        }
        Regex("""^(.*)\.z(\d{2})$""", RegexOption.IGNORE_CASE).matchEntire(name)?.let {
            // zip 分卷旧命名：.z01 第一卷…….zip 最后一卷（卷号未知，记 -1）
            return Volume(it.groupValues[1] + ".zip", it.groupValues[2].toInt())
        }
        return null
    }

    /**
     * 在同目录文件名中找齐 [first] 的全部分卷（按卷号排序）。
     * 返回 (有序卷名, 缺失卷号)；[first] 不是分卷时只含自身。
     */
    fun collectVolumes(first: String, siblings: List<String>): Pair<List<String>, List<Int>> {
        val volume = volumeOf(first) ?: return listOf(first) to emptyList()
        val group = siblings.mapNotNull { name ->
            val v = volumeOf(name)
            if (v != null && v.base.equals(volume.base, ignoreCase = true)) name to v.index else null
        }.sortedBy { it.second }
        if (group.isEmpty()) return listOf(first) to emptyList()
        val present = group.map { it.second }.toSet()
        val missing = (1..group.maxOf { it.second }).filter { it !in present }
        return group.map { it.first } to missing
    }

    /**
     * 文本字节解码：BOM 优先，其次严格 UTF-8，再在 GBK 与 Shift-JIS 间按
     * 假名/汉字命中打分。文件名与字幕内容共用。
     */
    fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        strictDecode(bytes, Charsets.UTF_8)?.let { return it }
        val gbk = decodeLenient(bytes, Charset.forName("GBK"))
        val sjis = decodeLenient(bytes, Charset.forName("Shift_JIS"))
        return if (score(sjis) > score(gbk)) sjis else gbk
    }

    private fun strictDecode(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    private fun decodeLenient(bytes: ByteArray, charset: Charset): String =
        String(bytes, charset)

    /** 假名与常用汉字加分，替换符与控制符扣分。 */
    private fun score(text: String): Int {
        var s = 0
        for (ch in text) {
            when {
                ch == '�' -> s -= 4
                ch in '぀'..'ヿ' -> s += 3 // 平假名/片假名
                ch in '一'..'鿿' -> s += 2 // 汉字
                ch.isISOControl() && ch != '\n' && ch != '\r' && ch != '\t' -> s -= 2
            }
        }
        return s
    }
}

/**
 * 字幕菜单里的一个字幕来源选项：来源名、文件名、地址、是否与当前音轨匹配。
 * 在线来源（[onlineKind] 非空）未下载时是占位项：[uri] 为空、[downloaded] 为 false，
 * 点选触发下载；[downloading] 下载中，[error] 上次下载失败原因（可重试）。
 */
data class SubpackChoice(
    val packName: String,
    val fileName: String,
    val uri: String,
    val matched: Boolean,
    val onlineKind: OnlineSubRules.Kind? = null,
    val downloaded: Boolean = true,
    val downloading: Boolean = false,
    val error: String? = null,
    /** 来源身份键（见 [SubtitleSelection]）：菜单选中态按它比对，不按文件地址。 */
    val selectionKey: String = "",
)

/**
 * 当前实际套用的字幕来源：地址、文件名（决定解析格式）与来源身份键。
 * 身份必须随套用一起贯通到界面——只存地址分不清本地包与在线源
 * 共享同一落盘文件时到底套用的是哪一份，菜单就标不出选中行。
 */
data class AppliedSubtitleSource(
    val uri: String,
    val fileName: String,
    val selectionKey: String,
)

/**
 * 字幕来源优先级（纯逻辑，审计 13）：手动选 > 站内自带 > 在线人工 >
 * 本地字幕包 > 在线AI。播放层判手动/站内，仓库判已落盘三档，
 * 两边共用这一份顺序，不再各写一条链。
 */
object SubtitlePriority {
    enum class Tier { MANUAL, SITE, ONLINE_MANUAL, LOCAL, ONLINE_AI }

    /** 五档齐备性 → 最高优先级一档；全无返回 null。 */
    fun decide(
        manual: Boolean,
        site: Boolean,
        onlineManual: Boolean,
        local: Boolean,
        onlineAi: Boolean,
    ): Tier? = when {
        manual -> Tier.MANUAL
        site -> Tier.SITE
        onlineManual -> Tier.ONLINE_MANUAL
        local -> Tier.LOCAL
        onlineAi -> Tier.ONLINE_AI
        else -> null
    }

    /** 已落盘三档的尝试顺序（在线人工 > 本地包 > 在线AI）。 */
    val cachedOrder: List<Tier> = listOf(Tier.ONLINE_MANUAL, Tier.LOCAL, Tier.ONLINE_AI)
}

/**
 * 字幕菜单选中态的身份键规则（纯逻辑，单测覆盖）。
 * 已落盘来源（本地包/在线缓存）以包 id 区分：同一内容文件被本地包与
 * 在线源共享时地址相同，靠包 id 才能标对行。手动文件/站内字幕以地址区分。
 */
object SubtitleSelection {
    /** 本机手动文件行。 */
    fun manualKey(uri: String): String = "manual:$uri"

    /** 站内字幕文件行。 */
    fun siteKey(url: String): String = "site:$url"

    /** 已落盘来源（本地包/在线人工/在线AI 的缓存包）的一份文件。 */
    fun packKey(packId: Long, uri: String): String = "pack:$packId:$uri"

    /** 在线未下载占位行：下载完成前不是实际套用来源，恒不选中。 */
    fun onlinePlaceholderKey(kind: OnlineSubRules.Kind): String = "online-pending:${kind.key}"

    /**
     * 一行是否当前套用：身份键相等即选中。旧版手动记录没有身份键
     * （[appliedKey] 为 manual: 前缀的兜底键）时，若该地址在菜单里
     * 只出现一次则标那行；出现多次（共享文件）无法分辨，不乱标，
     * 用户重新点选一次后身份键落盘即准确。
     */
    fun isSelected(
        appliedKey: String?,
        appliedUri: String?,
        rowKey: String,
        rowUri: String,
        allRowUris: List<String>,
    ): Boolean {
        if (appliedKey == null) return false
        if (rowKey.isNotEmpty() && rowKey == appliedKey) return true
        if (appliedUri.isNullOrEmpty() || rowUri != appliedUri) return false
        if (!appliedKey.startsWith("manual:")) return false
        return allRowUris.count { it == appliedUri } == 1
    }
}
