package com.nlhaiuy.asplayer.core

import kotlinx.serialization.Serializable

/** 要跟账号同步的“规则”：黑名单、白名单（词条文本）和收藏的作品系列（系列编号 → 系列名）。 */
data class Rules(
    val block: String = "",
    val allow: String = "",
    val series: Map<String, String> = emptyMap(),
) {
    fun union(other: Rules) = Rules(
        SearchSyntax.union(block, other.block),
        SearchSyntax.union(allow, other.allow),
        series + other.series,
    )
}

/**
 * OR-Set 同步条目：集合里的一项（标签/社团/声优收藏、黑白名单词条、系列收藏）。
 * [removed] 是墓碑：删除不消失，靠时间戳传播到其他设备；合并逐条取时间戳最新者，
 * 同一毫秒冲突时添加胜（add-wins）。多设备同时改不同条目互不覆盖。
 */
@Serializable
data class SyncEntry(
    val key: String,
    val value: String = "",
    val at: Long,
    val removed: Boolean = false,
) {
    /** 键规范化后的条目：黑白名单词条大小写/排除标记/站内 id 后缀不产生重复条目。 */
    fun normalized() = copy(key = normalizeKey(key))

    companion object {
        private val typedToken = Regex("""^\$-?(tag|va|circle|kw|code):([^$]*)\$""")

        /**
         * 规范化条目键。黑白名单（b:/a:）词条匹配不分大小写、排除标记在名单里无语义、
         * EMOE 条件芯片的站内 id 后缀不参与匹配，三者都归一，免得两台设备写法不同并存两条。
         * 旧键迁移靠 [merge]：规范化后同键取时间戳最大者。
         */
        fun normalizeKey(key: String): String {
            if (!key.startsWith("b:") && !key.startsWith("a:")) return key
            val token = key.drop(2)
            val m = typedToken.matchEntire(token)
            val normalized = if (m != null) {
                val name = m.groupValues[2].substringBefore('\u001F').trim().lowercase()
                "\$${m.groupValues[1]}:$name\$"
            } else token.removePrefix("-").lowercase()
            return key.take(2) + normalized
        }

        /**
         * 逐条合并：同键取 [at] 大者；同毫秒添加胜（add-wins）；
         * 同毫秒同存活态值不同（系列改名）取字典序大者——确定性裁决，两台设备收敛不乒乓。
         */
        fun merge(a: Collection<SyncEntry>, b: Collection<SyncEntry>): List<SyncEntry> {
            val map = LinkedHashMap<String, SyncEntry>()
            for (raw in a + b) {
                val e = raw.normalized()
                val old = map[e.key]
                val wins = old == null || e.at > old.at ||
                    (e.at == old.at && old.removed && !e.removed) ||
                    (e.at == old.at && old.removed == e.removed && e.value > old.value)
                if (wins) map[e.key] = e
            }
            return map.values.sortedBy { it.key }
        }

        /** 墓碑保留期：180 天。代价：离线超过保留期的设备回来，已删条目可能被它复活。 */
        const val TOMBSTONE_RETENTION_MS = 180L * 24 * 60 * 60 * 1000

        /** 清理过期墓碑，存活条目永不清理。 */
        fun gc(entries: Collection<SyncEntry>, now: Long): List<SyncEntry> =
            entries.filter { !it.removed || now - it.at <= TOMBSTONE_RETENTION_MS }

        /** 当前收藏+规则快照转条目（时间戳统一用 [at]，只用于首次迁移/云端旧格式）。 */
        fun fromSnapshot(favorites: List<Favorite>, rules: Rules, at: Long): List<SyncEntry> = buildList {
            val prefixes = mapOf("circle" to "c", "va" to "v", "tag" to "t")
            favorites.forEach { f ->
                val p = prefixes[f.kind] ?: return@forEach
                if (f.id.isNotBlank()) add(SyncEntry("f:$p:${f.id}", at = at))
            }
            SearchSyntax.tokens(rules.block).forEach { add(SyncEntry(normalizeKey("b:$it"), at = at)) }
            SearchSyntax.tokens(rules.allow).forEach { add(SyncEntry(normalizeKey("a:$it"), at = at)) }
            rules.series.forEach { (id, name) -> if (id.isNotBlank()) add(SyncEntry("s:$id", name, at)) }
        }
    }
}

/**
 * 混合逻辑时钟：新时间戳取 max(墙钟, 已见最大+1)，设备时钟调慢后新编辑也不会输给旧墓碑；
 * 见过云端条目后 [observe] 抬高水位。last 需持久化，重启不回退。
 */
class HybridClock(last: Long = 0L) {
    var last: Long = last
        private set

    @Synchronized
    fun stamp(now: Long): Long {
        last = maxOf(now, last + 1)
        return last
    }

    @Synchronized
    fun observe(at: Long) {
        if (at > last) last = at
    }

    @Synchronized
    fun observeAll(entries: Collection<SyncEntry>) = entries.forEach { observe(it.at) }

}

/** 存活条目还原收藏列表（只有编号，名字由调用方补）。 */
fun favoritesOf(entries: Collection<SyncEntry>): List<Favorite> {
    val kinds = mapOf("c" to "circle", "v" to "va", "t" to "tag")
    return entries.filter { !it.removed && it.key.startsWith("f:") }.mapNotNull { e ->
        val parts = e.key.split(":", limit = 3)
        val kind = kinds[parts.getOrNull(1)] ?: return@mapNotNull null
        val id = parts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        Favorite(kind, "", id)
    }
}

/**
 * 存活条目还原黑白名单与系列收藏。给了 [previous]（本地现文本）时保持本地原顺序：
 * 还存活的词条按原顺序、原写法保留，云端新增的按时间戳追加在后，不整段重排。
 */
fun rulesOf(entries: Collection<SyncEntry>, previous: Rules? = null): Rules {
    val alive = entries.filter { !it.removed }.map { it.normalized() }
    fun ordered(prefix: String, before: String?): String {
        val mine = alive.filter { it.key.startsWith(prefix) }
        val byKey = mine.associateBy { it.key }
        val kept = SearchSyntax.tokens(before.orEmpty())
            .filter { SyncEntry.normalizeKey(prefix + it) in byKey }
            .distinctBy { SyncEntry.normalizeKey(prefix + it) }
        val keptKeys = kept.map { SyncEntry.normalizeKey(prefix + it) }.toSet()
        val added = mine.filter { it.key !in keptKeys }
            .sortedWith(compareBy({ it.at }, { it.key })).map { it.key.drop(2) }
        return (kept + added).joinToString(" ")
    }
    val seriesAlive = alive.filter { it.key.startsWith("s:") }
    val seriesById = seriesAlive.associate { it.key.drop(2) to it.value }
    val series = LinkedHashMap<String, String>()
    previous?.series?.keys?.forEach { id -> seriesById[id]?.let { series[id] = it } }
    seriesAlive.sortedWith(compareBy({ it.at }, { it.key })).forEach { series.putIfAbsent(it.key.drop(2), it.value) }
    return Rules(
        block = ordered("b:", previous?.block),
        allow = ordered("a:", previous?.allow),
        series = series,
    )
}

/**
 * 云端存储格式：私享播放列表描述分片，列表名 `__APP_SYNC_0__`……
 * v3（OR-Set）：第 0 片 `v3:<毫秒时间戳>|` 开头，条目 `e:<Base64URL 键>:<a|r>:<毫秒>[:<Base64URL 值>]`，
 * 末尾 `h:<CRC32>` 校验整组分片，分片写一半被读到时校验失败、整次同步作废重试，不读残缺数据。
 * v2（整份覆盖）只读兼容：解码后按其时间戳转成条目参与合并。
 * 单片最多 480 字，按完整条目切开。
 */
object FavoriteCodec {
    const val PREFIX = "__APP_SYNC_"
    const val CHUNK = 480
    private val prefixes = mapOf("circle" to "c", "va" to "v", "tag" to "t")

    class Payload(val updatedAt: Long, val favorites: List<Favorite>, val rules: Rules? = null)

    private const val PART = 300
    private fun b64(text: String) = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))
    private fun unb64(text: String) = String(java.util.Base64.getUrlDecoder().decode(text), Charsets.UTF_8)
    private fun crc(text: String): String {
        val c = java.util.zip.CRC32(); c.update(text.toByteArray(Charsets.UTF_8)); return c.value.toString(36)
    }

    fun shardName(index: Int) = "$PREFIX${index}__"

    fun shardIndex(name: String): Int? =
        if (name.startsWith(PREFIX) && name.endsWith("__") && name.length > PREFIX.length + 2)
            name.substring(PREFIX.length, name.length - 2).toIntOrNull()
        else null

    /**
     * v3 编码：条目按键哈希分桶写分片，末尾附校验。分桶让一条增删只改它所在的那一片，
     * 不再移动后续分片边界、多片重写。解码与条目顺序无关，旧版可读；
     * 旧版推送会按 key 排序重切，不破坏格式。桶数随总量变化时整组重排一次。
     */
    fun encodeEntries(entries: List<SyncEntry>, updatedAt: Long): List<String> {
        val normalized = SyncEntry.merge(entries, emptyList())
        fun token(e: SyncEntry) = buildString {
            append("e:").append(b64(e.key)).append(':').append(if (e.removed) 'r' else 'a').append(':').append(e.at)
            if (e.value.isNotEmpty()) append(':').append(b64(e.value))
        }
        val tokens = normalized.map { it.key to token(it) }
        val check = "h:${crc(tokens.map { it.second }.sorted().joinToString("|"))}"
        val total = tokens.sumOf { it.second.length + 1 } + check.length + 16
        val buckets = maxOf(1, (total + CHUNK - 81) / (CHUNK - 80))
        val grouped = Array(buckets) { mutableListOf<String>() }
        tokens.forEach { (key, t) -> grouped[(key.hashCode() and Int.MAX_VALUE) % buckets] += t }
        val shards = mutableListOf<String>()
        grouped.forEachIndexed { bucket, list ->
            var current = StringBuilder(if (bucket == 0) "v3:$updatedAt|" else "")
            var first = current.isEmpty()
            // 校验 token 必须在整组最后，不参与桶内排序
            val ordered = if (bucket == buckets - 1) list.sorted() + check else list.sorted()
            for (t in ordered) {
                if (!first && current.length + 1 + t.length > CHUNK) {
                    shards += current.toString(); current = StringBuilder(); first = true
                }
                if (!first && current.isNotEmpty() && !current.endsWith('|')) current.append('|')
                current.append(t); first = false
            }
            shards += current.toString()
        }
        return shards
    }

    /**
     * 解码云端分片为条目。返回 null 表示云端无数据；校验失败（分片新旧混合）抛 [IllegalStateException]，
     * 调用方应放弃本次同步、下次重试，绝不能拿残缺数据覆盖本地。
     */
    fun decodeEntries(shards: List<String>): List<SyncEntry>? {
        val head = shards.firstOrNull()?.trim() ?: return null
        if (head.startsWith("v2:")) {
            val p = decode(shards) ?: return null
            return SyncEntry.fromSnapshot(p.favorites, p.rules ?: Rules(), p.updatedAt * 1000)
        }
        if (!head.startsWith("v3:")) throw UnknownSyncVersionException(head.substringBefore('|').take(16))
        val bar = head.indexOf('|')
        val tokens = buildList {
            shards.forEachIndexed { i, raw ->
                val text = raw.trim()
                val body = if (i == 0) (if (bar < 0) "" else head.substring(bar + 1)) else text
                if (body.isNotEmpty()) addAll(body.split('|'))
            }
        }
        val check = tokens.lastOrNull()?.takeIf { it.startsWith("h:") }
            ?: throw IllegalStateException("sync shards incomplete")
        val body = tokens.dropLast(1)
        // 校验按 token 排序算，与分片/桶顺序无关；旧版按 key 排序写的顺序与 token 排序
        // 不完全一致（Base64 后序），旧组校验失败时再按原顺序验一次兼容。
        if (check.drop(2) != crc(body.sorted().joinToString("|")) &&
            check.drop(2) != crc(body.joinToString("|"))
        ) throw IllegalStateException("sync shards mixed")
        return body.mapNotNull { t ->
            val parts = t.split(':')
            if (parts.size < 4 || parts[0] != "e") return@mapNotNull null
            runCatching {
                SyncEntry(
                    key = unb64(parts[1]),
                    value = if (parts.size > 4) unb64(parts[4]) else "",
                    at = parts[3].toLong(),
                    removed = parts[2] == "r",
                )
            }.getOrNull()
        }.sortedBy { it.key }
    }

    /** 云端是未知新版本格式：中止同步，绝不覆盖。 */
    class UnknownSyncVersionException(head: String) :
        IllegalStateException("sync data version unknown: $head")

    /** 分片选组结果：[descriptions] 按序号排好的有效组，[extraCount] 是组外多余/重复分片数（待清理）。 */
    class Selection(val descriptions: List<String>, val extraCount: Int)

    /**
     * 从可能含重复序号、残留尾片的分片里选出校验通过的一组。
     * 推送中途失败/删片失败会留下新旧混合或多余尾片；逐序号试组合（序号连续、可用更短组），
     * 以整组校验通过为准。选不出抛 [IllegalStateException]（待用户确认修复）；
     * 第 0 片是未知版本抛 [UnknownSyncVersionException]，不覆盖新版数据。
     * 无分片返回空组（云端无数据）；有分片但缺第 0 片抛错，不当无数据覆盖。
     */
    fun selectShards(candidates: List<Pair<Int, String>>): Selection {
        if (candidates.isEmpty()) return Selection(emptyList(), 0)
        val byIndex = candidates.groupBy({ it.first }, { it.second.trim() })
            .mapValues { it.value.distinct() }
        val heads = byIndex[0] ?: throw IllegalStateException("sync shards missing head")
        if (heads.none { it.startsWith("v2:") || it.startsWith("v3:") }) {
            throw UnknownSyncVersionException(heads.first().substringBefore('|').take(16))
        }
        val maxIndex = byIndex.keys.max()
        // 组合数封顶：重复分片通常只有一两处，超限时只试每序号第一候选与截断组
        var combos = 1L
        for (i in 0..maxIndex) combos *= (byIndex[i]?.size ?: 1) + 1L
        val options: (Int) -> List<String?> = if (combos <= 8192) {
            { i -> (byIndex[i].orEmpty() + listOf<String?>(null)) }
        } else {
            { i -> listOf(byIndex[i]?.firstOrNull(), null) }
        }
        var best: List<String>? = null
        fun dfs(index: Int, chosen: MutableList<String>) {
            if (best != null) return
            if (index > maxIndex) {
                if (chosen.isNotEmpty() && runCatching { decodeEntries(chosen) }.isSuccess) {
                    best = chosen.toList()
                }
                return
            }
            for (option in options(index)) {
                if (option == null) {
                    // 在此截断：更短的组（残留尾片在组外）
                    if (chosen.isNotEmpty() && runCatching { decodeEntries(chosen) }.isSuccess) {
                        best = chosen.toList(); return
                    }
                } else {
                    chosen += option; dfs(index + 1, chosen); chosen.removeAt(chosen.lastIndex)
                    if (best != null) return
                }
            }
        }
        dfs(0, mutableListOf())
        val chosen = best ?: throw IllegalStateException("sync shards mixed")
        return Selection(chosen, candidates.size - chosen.size)
    }

    // ---- v2 只读兼容（旧测试与旧云端数据） ----

    private fun ruleTokens(rules: Rules): List<String> = buildList {
        add("r:1")
        b64(rules.block).chunked(PART).forEach { add("b:$it") }
        b64(rules.allow).chunked(PART).forEach { add("a:$it") }
        rules.series.forEach { (id, name) -> if (id.isNotBlank() && ':' !in id && '|' !in id) add("s:$id:${b64(name)}") }
    }

    private fun token(f: Favorite): String? {
        val p = prefixes[f.kind] ?: return null
        val id = f.id.trim()
        return if (id.isEmpty() || '|' in id) null else "$p:$id"
    }

    fun encode(favorites: List<Favorite>, rules: Rules, updatedAt: Long): List<String> {
        val shards = mutableListOf<String>()
        var current = StringBuilder("v2:$updatedAt|")
        var first = true
        for (t in (favorites.mapNotNull(::token).distinct() + ruleTokens(rules))) {
            if (!first && current.length + 1 + t.length > CHUNK) {
                shards += current.toString(); current = StringBuilder(); first = true
            }
            if (!first) current.append('|')
            current.append(t); first = false
        }
        shards += current.toString()
        return shards
    }

    fun decode(shards: List<String>): Payload? {
        val head = shards.firstOrNull()?.trim() ?: return null
        if (!head.startsWith("v2:")) return null
        val bar = head.indexOf('|')
        val updatedAt = head.substring(3, if (bar < 0) head.length else bar).toLongOrNull() ?: return null
        val result = LinkedHashSet<Favorite>()
        var hasRules = false
        val block = StringBuilder(); val allow = StringBuilder()
        val series = LinkedHashMap<String, String>()
        shards.forEachIndexed { i, raw ->
            val text = raw.trim()
            val body = if (i == 0) (if (bar < 0) "" else head.substring(bar + 1)) else text
            body.split('|').forEach { t ->
                when {
                    t == "r:1" -> { hasRules = true; return@forEach }
                    t.startsWith("b:") -> { block.append(t.substring(2).trim()); return@forEach }
                    t.startsWith("a:") -> { allow.append(t.substring(2).trim()); return@forEach }
                    t.startsWith("s:") -> {
                        val parts = t.split(':', limit = 3)
                        if (parts.size == 3) runCatching { series[parts[1]] = unb64(parts[2]) }
                        return@forEach
                    }
                }
                val kind = prefixes.entries.firstOrNull { t.startsWith(it.value + ":") }?.key ?: return@forEach
                val id = t.substring(2).trim()
                if (id.isNotEmpty()) result += Favorite(kind, "", id)
            }
        }
        val rules = if (hasRules) runCatching { Rules(unb64(block.toString()), unb64(allow.toString()), series) }.getOrNull() else null
        return Payload(updatedAt, result.toList(), rules)
    }
}
