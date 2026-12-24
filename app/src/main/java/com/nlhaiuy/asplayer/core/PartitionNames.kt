package com.nlhaiuy.asplayer.core

import androidx.annotation.StringRes
import com.nlhaiuy.asplayer.R

/** 各分区显示名的单一来源：标题、选择器菜单、站点名、弹窗与句子模板都引用这里，改名只改这一处。
 * 站点名是专有名词不译；本地音声库走字符串资源。 */
object PartitionNames {
    @StringRes val LOCAL_RES: Int = R.string.partition_local
    const val ASMR = "ASMRONE"
    const val JP = "JPASMR"
    const val A18 = "ASMR18"
    const val JASMR = "JASMR"
    const val EMOE = "EMOE"

    /** 专有名词分区名；本地分区返回 null，调用方用 [LOCAL_RES] 解析。 */
    fun label(key: String): String? = when (key) {
        "asmr" -> ASMR
        "jp" -> JP
        "a18" -> A18
        "jasmr" -> JASMR
        "emoe" -> EMOE
        else -> null
    }

    @StringRes
    fun labelRes(key: String): Int? = if (key == "local") LOCAL_RES else null
}
