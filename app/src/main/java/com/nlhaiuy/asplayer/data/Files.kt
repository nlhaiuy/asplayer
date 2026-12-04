package com.nlhaiuy.asplayer.data

/** 与平台无关的文件名匹配规则。 */
object Files {
    private val audio = setOf("mp3", "m4a", "m4b", "aac", "flac", "wav", "ogg", "opus", "mka", "mp4")
    private val image = setOf("jpg", "jpeg", "png", "webp")
    private val coverNames = listOf("cover", "folder", "front", "jacket", "main")

    private fun ext(name: String) = name.substringAfterLast('.', "").lowercase()
    private fun base(name: String) = name.substringBeforeLast('.')

    fun isAudio(name: String) = ext(name) in audio
    fun isImage(name: String) = ext(name) in image
    fun isSubtitle(name: String) = ext(name) == "vtt"

    /** 支持 `曲目.vtt` 与 `曲目.mp3.vtt` 两种命名。 */
    fun matchSubtitle(audioName: String, subtitles: Collection<String>): String? {
        val full = "$audioName.vtt"
        val short = "${base(audioName)}.vtt"
        return subtitles.firstOrNull { it.equals(full, ignoreCase = true) }
            ?: subtitles.firstOrNull { it.equals(short, ignoreCase = true) }
    }

    fun pickCover(images: Collection<String>): String? =
        coverNames.firstNotNullOfOrNull { wanted ->
            images.firstOrNull { base(it).equals(wanted, ignoreCase = true) }
        } ?: images.minWithOrNull(naturalOrder)

    fun title(name: String) = base(name)

    /** 自然排序：track2 排在 track10 之前。 */
    val naturalOrder = Comparator<String> { a, b ->
        var i = 0
        var j = 0
        var result = 0
        while (result == 0 && i < a.length && j < b.length) {
            if (a[i].isDigit() && b[j].isDigit()) {
                var ei = i
                var ej = j
                while (ei < a.length && a[ei].isDigit()) ei++
                while (ej < b.length && b[ej].isDigit()) ej++
                val x = a.substring(i, ei).trimStart { Character.digit(it, 10) == 0 }
                val y = b.substring(j, ej).trimStart { Character.digit(it, 10) == 0 }
                result = if (x.length != y.length) x.length - y.length else x.compareTo(y)
                i = ei
                j = ej
            } else {
                result = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
                i++
                j++
            }
        }
        if (result != 0) result else (a.length - i) - (b.length - j)
    }

    /** 占位封面上显示的字：跳过括号和符号，取第一个文字或数字。 */
    fun placeholderGlyph(name: String): String {
        // 开头的【标签】通常是分类而非作品名
        val stripped = name.replace(Regex("""^\s*([\[【(（][^\]】)）]*[\]】)）]\s*)+"""), "")
        val text = stripped.ifBlank { name }
        var i = 0
        while (i < text.length) {
            val code = text.codePointAt(i)
            if (Character.isLetterOrDigit(code)) return String(Character.toChars(code)).uppercase()
            i += Character.charCount(code)
        }
        return "♪"
    }

    /** 同一名称总是得到同一配色。 */
    fun placeholderColor(name: String, count: Int): Int = Math.floorMod(name.hashCode(), count)

    /** 发布包命名为 asplayer-<versionCode>.apk。 */
    fun apkVersionCode(fileName: String): Int? =
        Regex("""asplayer-(\d+)\.apk""").matchEntire(fileName)?.groupValues?.get(1)?.toIntOrNull()

    fun formatTime(ms: Long): String {
        val total = (ms.coerceAtLeast(0)) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        val mm = m.toString().padStart(if (h > 0) 2 else 1, '0')
        val ss = s.toString().padStart(2, '0')
        return if (h > 0) "$h:$mm:$ss" else "$mm:$ss"
    }
}
