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
    companion object {
        /** 逐条合并：同键取 [at] 大者，相等取未删除者。 */
        fun merge(a: Collection<SyncEntry>, b: Collection<SyncEntry>): List<SyncEntry> {
            val map = LinkedHashMap<String, SyncEntry>()
            for (e in a + b) {
                val old = map[e.key]
                if (old == null || e.at > old.at || (e.at == old.at && old.removed && !e.removed)) map[e.key] = e
            }
            return map.values.sortedBy { it.key }
        }

        /** 当前收藏+规则快照转条目（时间戳统一用 [at]，只用于首次迁移/云端旧格式）。 */
        fun fromSnapshot(favorites: List<Favorite>, rules: Rules, at: Long): List<SyncEntry> = buildList {
            val prefixes = mapOf("circle" to "c", "va" to "v", "tag" to "t")
            favorites.forEach { f ->
                val p = prefixes[f.kind] ?: return@forEach
                if (f.id.isNotBlank()) add(SyncEntry("f:$p:${f.id}", at = at))
            }
            SearchSyntax.tokens(rules.block).forEach { add(SyncEntry("b:$it", at = at)) }
            SearchSyntax.tokens(rules.allow).forEach { add(SyncEntry("a:$it", at = at)) }
            rules.series.forEach { (id, name) -> if (id.isNotBlank()) add(SyncEntry("s:$id", name, at)) }
        }
    }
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

/** 存活条目还原黑白名单与系列收藏。 */
fun rulesOf(entries: Collection<SyncEntry>): Rules {
    val alive = entries.filter { !it.removed }
    return Rules(
        block = alive.filter { it.key.startsWith("b:") }.joinToString(" ") { it.key.drop(2) },
        allow = alive.filter { it.key.startsWith("a:") }.joinToString(" ") { it.key.drop(2) },
        series = alive.filter { it.key.startsWith("s:") }.associate { it.key.drop(2) to it.value },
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

    /** v3 编码：条目逐条写，末尾附校验。 */
    fun encodeEntries(entries: List<SyncEntry>, updatedAt: Long): List<String> {
        val tokens = entries.sortedBy { it.key }.map { e ->
            buildString {
                append("e:").append(b64(e.key)).append(':').append(if (e.removed) 'r' else 'a').append(':').append(e.at)
                if (e.value.isNotEmpty()) append(':').append(b64(e.value))
            }
        }
        val all = tokens + "h:${crc(tokens.joinToString("|"))}"
        val shards = mutableListOf<String>()
        var current = StringBuilder("v3:$updatedAt|")
        var first = true
        for (t in all) {
            if (!first && current.length + 1 + t.length > CHUNK) {
                shards += current.toString(); current = StringBuilder(); first = true
            }
            if (!first) current.append('|')
            current.append(t); first = false
        }
        shards += current.toString()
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
        if (!head.startsWith("v3:")) return null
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
        if (check.drop(2) != crc(body.joinToString("|"))) throw IllegalStateException("sync shards mixed")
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
        }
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
