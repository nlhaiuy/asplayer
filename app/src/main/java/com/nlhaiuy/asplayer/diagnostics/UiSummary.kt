package com.nlhaiuy.asplayer.diagnostics

/** 标记文件开头的摘要：从事件行（“时间 类别: 内容”）里数出要点。 */
fun summarizeUiEvents(events: List<String>): List<String> {
    fun of(tag: String) = events.filter { it.substringAfter(' ').startsWith("$tag: ") }
    val jank = of("掉帧").mapNotNull { Regex("""(\d+) ms""").find(it)?.groupValues?.get(1)?.toInt() }
    val anomalies = of("异常")
    val stacks = of("页面栈")
    return buildList {
        add(
            "页面栈变化 ${stacks.size} 次，返回手势记录 ${of("返回手势").size} 条，触摸 ${of("触摸").size} 次，" +
                "掉帧 ${jank.size} 次" + (jank.maxOrNull()?.let { "（最长 $it ms）" } ?: "") + "，异常 ${anomalies.size} 条"
        )
        addAll(anomalies)
        addAll(stacks.takeLast(5))
    }
}
