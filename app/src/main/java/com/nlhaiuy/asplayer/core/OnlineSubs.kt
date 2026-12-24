package com.nlhaiuy.asplayer.core

/**
 * 在线字幕源（油猴脚本「ASMR Online 字幕补充」作者服务器）的纯规则：
 * 索引解析与去重、目录候选顺序、优先级与徽标/筛选判定。
 * 网络与缓存落盘在 data/SubpackRepository；这里与平台无关，单测直接覆盖。
 */
object OnlineSubRules {
    const val BASE_URL = "https://one.10071008.xyz/"
    const val INDEX_URL = BASE_URL + "api/index.json"

    /** 索引刷新间隔：与脚本一致 1 小时，过期才后台刷新。 */
    const val REFRESH_INTERVAL_MS = 60L * 60 * 1000

    /**
     * 服务器只放行浏览器式请求（真机探针实测：默认 UA 被 Cloudflare 拦 403，
     * 浏览器 UA + asmr.one 的 Referer/Origin 正常），请求统一带这组头。
     */
    val HEADERS: Map<String, String> = mapOf(
        "User-Agent" to HttpIdentity.ONLINE_SUBS_UA,
        "Referer" to HttpIdentity.ONLINE_SUBS_REFERER,
        "Origin" to HttpIdentity.ONLINE_SUBS_ORIGIN,
    )

    enum class Kind(val key: String, @androidx.annotation.StringRes val labelRes: Int) {
        MANUAL("manual", com.nlhaiuy.asplayer.R.string.online_sub_manual),
        AI("ai", com.nlhaiuy.asplayer.R.string.online_sub_ai),
    }

    /** 索引里一个目录来源：同 kind 可有多个目录，顺序即下载尝试顺序。 */
    data class SourceDir(val kind: Kind, val dir: String, val ids: Set<String>)

    data class Index(
        val version: String,
        val updatedAt: String,
        val dirs: List<SourceDir>,
    ) {
        /** 某 kind 的唯一作品编号集（多目录去重）。 */
        fun codes(kind: Kind): Set<String> =
            dirs.filter { it.kind == kind }.flatMapTo(mutableSetOf()) { it.ids }

        val manualCodes: Set<String> get() = codes(Kind.MANUAL)
        val aiCodes: Set<String> get() = codes(Kind.AI)
        val allCodes: Set<String> get() = manualCodes + aiCodes

        /** 某作品在某 kind 下的目录候选（索引顺序，下载失败依次试下一个）。 */
        fun dirsFor(kind: Kind, code: String): List<String> =
            dirs.filter { it.kind == kind && code in it.ids }.map { it.dir }

        fun has(kind: Kind, code: String): Boolean = dirsFor(kind, code).isNotEmpty()
    }

    /** 编号规范化：大写，数字段不足 6 位补零（与脚本 normId 一致）；不是编号返回 null。 */
    fun normalizeCode(raw: String?): String? {
        val match = Regex("""\b(RJ|BJ|VJ)(\d{5,9})\b""", RegexOption.IGNORE_CASE)
            .find(raw ?: return null) ?: return null
        val prefix = match.groupValues[1].uppercase()
        val digits = match.groupValues[2]
        return prefix + if (digits.length < 6) digits.padStart(6, '0') else digits
    }

    /** 解析索引 {version, updatedAt, sources:[{key,label,dir,ids}]}；结构不对返回 null。 */
    fun parseIndex(text: String): Index? {
        val root = runCatching { Json.parse(text).obj() }.getOrNull() ?: return null
        val dirs = root["sources"].list().mapNotNull { raw ->
            val item = raw.obj() ?: return@mapNotNull null
            val dir = item.str("dir") ?: return@mapNotNull null
            // 脚本语义：key 不是 manual 一律按 ai
            val kind = if (item.str("key") == Kind.MANUAL.key) Kind.MANUAL else Kind.AI
            val ids = item["ids"].list().filterIsInstance<String>()
                .mapNotNullTo(linkedSetOf()) { normalizeCode(it) }
            SourceDir(kind, dir, ids)
        }
        if (dirs.isEmpty()) return null
        return Index(
            version = root["version"]?.toString() ?: "",
            updatedAt = root["updatedAt"]?.toString() ?: "",
            dirs = dirs,
        )
    }

    /** 单部字幕 zip 地址：BASE + dir + 规范化编号 + ".zip"（与脚本 pkgUrl 一致）。 */
    fun zipUrl(dir: String, code: String): String = BASE_URL + dir + code + ".zip"

    /** 索引是否过期：从没查过或距上次检查超过刷新间隔。 */
    fun isStale(checkedAtMs: Long, nowMs: Long): Boolean =
        checkedAtMs <= 0 || nowMs - checkedAtMs >= REFRESH_INTERVAL_MS

    /**
     * 播放时需要后台下载的在线 kind（手动/站内已决定时调用方不问这里）：
     * 有在线人工且未缓存 → 人工（优先于本地包）；
     * 本地包没匹配上当前音轨且有在线 AI 未缓存 → AI（补缺）；
     * 其余不需要下载。已缓存的由调用方直接取用，不走下载。
     */
    fun pendingKind(
        index: Index?,
        code: String?,
        cachedKinds: Set<Kind>,
        localMatched: Boolean,
    ): Kind? {
        if (index == null || code == null) return null
        val normalized = normalizeCode(code) ?: return null
        if (Kind.MANUAL !in cachedKinds && index.has(Kind.MANUAL, normalized)) return Kind.MANUAL
        if (!localMatched && Kind.AI !in cachedKinds && index.has(Kind.AI, normalized)) return Kind.AI
        return null
    }

    /**
     * 打开详情时预下载的 kind（作品级判定，没有逐轨信息）：
     * 站内无字幕且有在线人工 → 人工；本地包没有这部且有在线 AI → AI。
     * 已缓存的不重复下。
     */
    fun prefetchKind(
        index: Index?,
        code: String?,
        cachedKinds: Set<Kind>,
        siteHasSubtitle: Boolean,
        localHasWork: Boolean,
    ): Kind? {
        if (index == null || code == null) return null
        val normalized = normalizeCode(code) ?: return null
        if (!siteHasSubtitle && Kind.MANUAL !in cachedKinds &&
            index.has(Kind.MANUAL, normalized)
        ) {
            return Kind.MANUAL
        }
        if (!localHasWork && Kind.AI !in cachedKinds && index.has(Kind.AI, normalized)) {
            return Kind.AI
        }
        return null
    }

    /** 卡片字幕图标的来源词（只进无障碍描述，不显示文字）：本地包优先，其次在线，都没有不显示（站内另算）。 */
    fun badge(localHas: Boolean, onlineHas: Boolean): Int? = when {
        localHas -> com.nlhaiuy.asplayer.R.string.tab_local
        onlineHas -> com.nlhaiuy.asplayer.R.string.badge_online
        else -> null
    }

    /** 「只看有字幕」判定：站内、本地包、在线（开关开时）任一有即显示。 */
    fun subtitleVisible(
        siteHas: Boolean,
        code: String,
        localCodes: Set<String>,
        onlineCodes: Set<String>,
    ): Boolean = siteHas || code.uppercase() in localCodes || code.uppercase() in onlineCodes
}
