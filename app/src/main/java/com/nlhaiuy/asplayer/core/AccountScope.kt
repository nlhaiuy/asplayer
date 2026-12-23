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

    // ---- ASMRONE 历史/快捷封面/续播存档的账号作用域键（审计 12）----
    // 旧版是全局键（onlineHistory / tileCover:<来源> / onlineResume），换账号
    // 历史与封面照旧显示上一账号的。新键带 scope，旧全局数据由升级后第一个
    // 读取的空间认领（见 Store），认领后删旧键，不串号。

    fun historyKey(scope: String): String = "onlineHistory|$scope"

    fun resumeKey(scope: String): String = "onlineResume|$scope"

    fun tileCoverKey(scope: String, source: String): String = "tileCover:$scope|$source"

    /** 旧全局快捷封面键（来源不含 |，与新键可区分）。 */
    fun legacyTileCoverSource(key: String): String? =
        key.removePrefix("tileCover:").takeIf { key.startsWith("tileCover:") && '|' !in it && it.isNotEmpty() }

    // ---- 收藏同步桶键（审计 37）----
    // 旧桶键只有账号名：同名账号在不同实例（自定义接口地址）共用一个本地桶，
    // 条目与墓碑串实例。新桶键就是账号空间本身（站点地址+账号），
    // 未登录桶同理按站点分开；旧桶由第一个读取的同名空间认领迁移。

    fun syncBucketKey(host: String, account: String?): String = of(host, account)

    /** 旧桶键：账号名本身，未登录为 __local__。 */
    fun legacySyncBucketKey(account: String?): String = account ?: "__local__"

    /**
     * 旧全局键认领判定（纯逻辑，审计 13）：作用域键已存在用它；
     * 只有旧全局键时由第一个读取的空间认领（搬过去并删旧键）；
     * 都没有用默认值。历史/续播/快捷封面共用，不串号。
     */
    enum class LegacyClaim { USE_SCOPED, CLAIM_LEGACY, USE_DEFAULT }

    fun legacyClaim(scopedExists: Boolean, legacyExists: Boolean): LegacyClaim = when {
        scopedExists -> LegacyClaim.USE_SCOPED
        legacyExists -> LegacyClaim.CLAIM_LEGACY
        else -> LegacyClaim.USE_DEFAULT
    }

    /** owner/localBase 旧值只有账号名：按当前站点地址补成空间；已是空间原样。 */
    fun syncOwnerScope(stored: String?, host: String): String? = stored?.let {
        if (it.startsWith("h:")) it else of(host, it)
    }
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
