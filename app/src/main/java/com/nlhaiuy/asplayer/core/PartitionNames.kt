package com.nlhaiuy.asplayer.core

/** 各分区显示名的单一来源：标题、选择器菜单、站点名、弹窗与句子模板都引用这里，改名只改这一处。 */
object PartitionNames {
    const val LOCAL = "本地音声库"
    const val ASMR = "ASMRONE"
    const val JP = "JPASMR"
    const val A18 = "ASMR18"
    const val JASMR = "JASMR"
    const val HENTAI = "HentaiASMR"

    fun label(key: String): String = when (key) {
        "local" -> LOCAL
        "asmr" -> ASMR
        "jp" -> JP
        "a18" -> A18
        "jasmr" -> JASMR
        "hentai" -> HENTAI
        else -> key
    }
}
