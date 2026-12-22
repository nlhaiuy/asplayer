package com.nlhaiuy.asplayer.core

/**
 * 账号数据空间：缓存键按「站点地址 + 账号」分空间，切换只换空间不删数据，
 * 切回来原空间的列表缓存、标记与计数都还在。未登录是独立空间。
 */
object AccountScope {
    fun of(host: String, account: String?): String =
        "h:${host.trim().trimEnd('/')}|a:${account?.trim()?.takeIf { it.isNotEmpty() } ?: "-"}"

    fun cacheKey(scope: String, key: String): String = "$scope|$key"

    /**
     * 站点本地架在 Room site_shelf 里的 site 列值：EMOE 按账号空间分开
     * （进度/历史切账号只换空间不删数据），其他站点无账号、保持原 key。
     */
    fun shelfSiteKey(siteKey: String, scope: String): String =
        if (siteKey == "emoe") "emoe|$scope" else siteKey
}

/**
 * 播放位置推算：事件到达时记锚点（位置 + 单调时钟 + 倍速 + 是否真在播），
 * 界面按帧时钟从锚点推算当前位置，不再定时轮询采样。
 */
object PlaybackClock {
    fun positionAt(
        anchorMs: Long,
        anchorElapsedMs: Long,
        nowElapsedMs: Long,
        speed: Float,
        playing: Boolean,
        durationMs: Long = 0L,
    ): Long {
        if (!playing || speed <= 0f) return anchorMs.coerceAtLeast(0)
        val advanced = anchorMs + ((nowElapsedMs - anchorElapsedMs).coerceAtLeast(0) * speed).toLong()
        val capped = if (durationMs > 0) advanced.coerceAtMost(durationMs) else advanced
        return capped.coerceAtLeast(0)
    }

    /**
     * 距下一句歌词边界还有多久（真实时间，已除倍速）：悬浮歌词按边界定时唤醒，
     * 不轮询。没有下一句返回 null；已越过边界返回 0。
     */
    fun nextCueDelayMs(cueStartsMs: List<Long>, positionMs: Long, speed: Float): Long? {
        val next = cueStartsMs.firstOrNull { it > positionMs } ?: return null
        if (speed <= 0f) return null
        return ((next - positionMs) / speed).toLong().coerceAtLeast(0)
    }
}
