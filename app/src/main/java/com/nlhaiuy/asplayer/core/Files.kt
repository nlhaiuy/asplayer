package com.nlhaiuy.asplayer.core

/** 与平台无关的文件名规则。 */
object Files {
    private val audio = setOf("mp3", "m4a", "m4b", "aac", "flac", "wav", "ogg", "opus", "mka", "mp4")
    private val image = setOf("jpg", "jpeg", "png", "webp")
    private val subtitle = listOf("vtt", "lrc", "srt", "ass")
    private val coverNames = listOf("cover", "folder", "front", "jacket", "main")

    fun ext(name: String) = name.substringAfterLast('.', "").lowercase()
    fun base(name: String) = name.substringBeforeLast('.')

    private val video = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v")

    fun isAudio(name: String) = ext(name) in audio
    fun isVideo(name: String) = ext(name) in video
    fun isImage(name: String) = ext(name) in image
    fun isSubtitle(name: String) = ext(name) in subtitle
    /** 台本与说明：txt 与 pdf（pdf 以前详情里看不见，2026-12-21 纳入文档节内置看）。 */
    fun isDocument(name: String) = ext(name) in setOf("txt", "pdf")

    fun isPdf(name: String) = ext(name) == "pdf"

    /**
     * 字幕文件名的兜底匹配键：`曲目.mp3.vtt` 这类双扩展名返回曲目名（小写），
     * 供字幕索引按曲目名查；普通 `曲目.vtt` 返回 null（走同名精确匹配）。
     */
    fun subtitleFallbackKey(name: String): String? {
        val inner = base(name)
        return if (ext(inner) in audio) base(inner).lowercase() else null
    }

    /** 名字明确表示封面的图片。 */
    fun isNamedCover(name: String): Boolean {
        val b = base(name).lowercase()
        return b in coverNames || b.endsWith("_img_main")
    }

    fun pickCover(images: Collection<String>): String? =
        coverNames.firstNotNullOfOrNull { wanted -> images.firstOrNull { base(it).equals(wanted, true) } }
            ?: images.firstOrNull(::isNamedCover)
            ?: images.minWithOrNull(Text.naturalOrder)

    /**
     * 支持 `曲目.vtt` 与 `曲目.mp3.vtt`；同名字幕按 vtt、lrc、srt 优先。
     * 也接受 `曲目.wav.vtt` 配 `曲目.mp3`（同一作品的多格式版本共用字幕）。
     */
    fun matchSubtitle(audioName: String, subtitles: Collection<String>): String? {
        val short = base(audioName)
        for (e in subtitle) {
            subtitles.firstOrNull { it.equals("$audioName.$e", true) || it.equals("$short.$e", true) }
                ?.let { return it }
        }
        return subtitles.firstOrNull { candidate ->
            val inner = base(candidate)
            ext(inner) in audio && base(inner).equals(short, true)
        }
    }

    /** 发布包命名为 asplayer-<versionCode>.apk。 */
    fun apkVersionCode(fileName: String): Int? =
        Regex("""asplayer-(\d+)\.apk""").matchEntire(fileName)?.groupValues?.get(1)?.toIntOrNull()
}

/** DLsite 作品编号（RJ / VJ / BJ + 6 或 8 位数字）。 */
object WorkCode {
    private val pattern = Regex("""(?<![A-Za-z])(RJ|VJ|BJ)(\d{8}|\d{6})(?!\d)""", RegexOption.IGNORE_CASE)

    fun find(text: String): String? = pattern.findAll(text).lastOrNull()?.value?.uppercase()

    /** 手动输入时接受带前后缀的文本；纯数字按 RJ 处理。 */
    fun fromInput(input: String): String? {
        val trimmed = input.trim()
        return find(trimmed)
            ?: trimmed.takeIf { (it.length == 6 || it.length == 8) && it.all(Char::isDigit) }?.let { "RJ$it" }
    }

    /**
     * 搜索框文本里识别作品编号（推荐栏「全站搜索」入口用）：只看普通词与
     * 番号/关键词芯片，标签/声优/社团芯片和排除词不算；多个编号取最后一个
     * （与 [find] 一致）。识别规则同 [fromInput]：RJ/VJ/BJ + 6 或 8 位数字，
     * 大小写不敏感，可带前后缀（标题、链接）；纯 6/8 位数字按 RJ。
     */
    fun fromSearchText(text: String): String? =
        SearchSyntax.parse(text)
            .filter { !it.exclude && it.kind in setOf(null, "kw", "code") }
            .mapNotNull { fromInput(it.value) }
            .lastOrNull()

    private fun category(code: String) = when (code.take(2)) {
        "VJ" -> "professional"
        "BJ" -> "books"
        else -> "doujin"
    }

    /** 图床按每 1000 个编号分目录，目录名为向上取整后的编号。 */
    fun coverUrl(code: String): String {
        val digits = code.drop(2)
        val group = (digits.toLong() + 999) / 1000 * 1000
        val folder = code.take(2) + group.toString().padStart(digits.length, '0')
        return "https://img.dlsite.jp/modpub/images2/work/${category(code)}/$folder/${code}_img_main.jpg"
    }

    private fun site(code: String) = when (code.take(2)) {
        "VJ" -> "pro"
        "BJ" -> "books"
        else -> "maniax"
    }

    fun pageUrl(code: String) = "https://www.dlsite.com/${site(code)}/work/=/product_id/$code.html"
}

/** 快退、快进的固定秒数。 */
const val SKIP_BACK = 5
const val SKIP_FORWARD = 30
