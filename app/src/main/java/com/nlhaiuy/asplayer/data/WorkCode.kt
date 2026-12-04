package com.nlhaiuy.asplayer.data

/** DLsite 作品编号（RJ / VJ / BJ + 6 或 8 位数字）。 */
object WorkCode {
    private val pattern = Regex("""(?<![A-Za-z])(RJ|VJ|BJ)(\d{8}|\d{6})(?!\d)""", RegexOption.IGNORE_CASE)

    fun find(text: String): String? = pattern.findAll(text).lastOrNull()?.value?.uppercase()

    /** 图床按每 1000 个编号分目录，目录名为向上取整后的编号。 */
    fun coverUrl(code: String): String {
        val prefix = code.take(2)
        val digits = code.drop(2)
        val group = (digits.toLong() + 999) / 1000 * 1000
        val folder = prefix + group.toString().padStart(digits.length, '0')
        val category = when (prefix) {
            "VJ" -> "professional"
            "BJ" -> "books"
            else -> "doujin"
        }
        return "https://img.dlsite.jp/modpub/images2/work/$category/$folder/${code}_img_main.jpg"
    }
}
