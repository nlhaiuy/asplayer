package com.nlhaiuy.asplayer.core

/**
 * 封面候选链的解析结果共享：卡片端试出哪张能显示（本号 404 切原版号等），
 * 详情端直接用那张，不从头重试已失败的地址——否则共享转场渲染目标端时
 * 图片还没加载完，会露出耳机无封面占位图。失败地址也记住，同一进程内跳过。
 */
class CoverResolutionCache {
    private val resolved = mutableMapOf<String, String>()
    private val failed = mutableSetOf<String>()

    fun candidates(uri: String?, fallbacks: List<String>): List<String> =
        (listOfNotNull(uri) + fallbacks).filter { it.isNotBlank() }.distinct()

    /** 这条链已解析成功的那张（链里任一地址被解析过都算）；没有返回 null。 */
    fun resolvedFor(candidates: List<String>): String? =
        candidates.firstNotNullOfOrNull { resolved[it] }

    /** 起始尝试下标：已解析成功的那张优先，其次第一个没失败过的；全失败返回链长（无图）。 */
    fun initialAttempt(candidates: List<String>): Int {
        val hit = resolvedFor(candidates)
        if (hit != null) {
            val index = candidates.indexOf(hit)
            if (index >= 0) return index
        }
        val first = candidates.indexOfFirst { it !in failed }
        return if (first >= 0) first else candidates.size
    }

    fun recordSuccess(candidates: List<String>, url: String) {
        failed.remove(url)
        candidates.forEach { resolved[it] = url }
        resolved[url] = url
    }

    fun recordFailure(url: String) {
        failed += url
    }

    fun isFailed(url: String): Boolean = url in failed
}

/** 全进程共用一份：卡片、详情、系列卡、预加载都读写它。 */
object CoverResolutions {
    val cache = CoverResolutionCache()
}
