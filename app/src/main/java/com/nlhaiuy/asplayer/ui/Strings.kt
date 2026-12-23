package com.nlhaiuy.asplayer.ui

/**
 * 高频动作词常量（审计 52）：不全量迁移字符串资源，只把多处重复、
 * 已出现同义漂移的动作词收口到一处，改词只改这里。
 * 一次性文案仍就地写，不为抽而抽。
 */
internal object UiStrings {
    const val CANCEL = "取消"
    const val CLOSE = "关闭"
    const val RETRY = "重试"
    const val DELETE = "删除"
    const val CLEAR_HISTORY = "清空历史"
    const val OPEN_DLSITE = "在 DLsite 打开"
    const val ALL_SITES_SEARCH = "全站搜索"
}
