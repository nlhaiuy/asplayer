package com.nlhaiuy.asplayer.core

/** 要跟账号同步的“规则”：黑名单、白名单（词条文本）和收藏的作品系列（系列编号 → 系列名）。 */
data class Rules(
    val block: String = "",
    val allow: String = "",
    val series: Map<String, String> = emptyMap(),
) {
    /** 并集：词条去重，系列按编号合并（同编号以 [other] 为准）。 */
    fun union(other: Rules) = Rules(
        SearchSyntax.union(block, other.block),
        SearchSyntax.union(allow, other.allow),
        series + other.series,
    )
}

/**
 * 标签收藏的云端存储格式：把收藏写进私享播放列表的“描述”里，列表名为 `__APP_SYNC_0__`、`__APP_SYNC_1__`……
 *
 * 第 0 片以 `v2:<秒级时间戳>|` 开头，后面是用 `|` 隔开的站内编号：`c:社团`、`v:声优`、`t:标签`。
 * 同一串条目里还带着黑白名单和系列收藏（旧版本读到会忽略）：`r:1` 表示带有规则；`b:`、`a:` 是黑名单、白名单文本的
 * Base64URL 片段（按顺序拼回）；`s:<系列编号>:<Base64URL 系列名>` 是一个收藏的系列。
 * 站内描述上限 500 字，单片最多 480 字，按完整条目切开；收藏变少时多出的尾片由调用方删掉。
 */
object FavoriteCodec {
    const val PREFIX = "__APP_SYNC_"
    const val CHUNK = 480
    private const val VERSION = "v2"
    private val prefixes = mapOf("circle" to "c", "va" to "v", "tag" to "t")

    /** 云端只存编号，名字由调用方用站内目录补回。 */
    class Payload(val updatedAt: Long, val favorites: List<Favorite>, val rules: Rules? = null)

    private const val PART = 300
    private fun b64(text: String) = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))
    private fun unb64(text: String) = String(java.util.Base64.getUrlDecoder().decode(text), Charsets.UTF_8)

    private fun ruleTokens(rules: Rules): List<String> = buildList {
        add("r:1")
        b64(rules.block).chunked(PART).forEach { add("b:$it") }
        b64(rules.allow).chunked(PART).forEach { add("a:$it") }
        rules.series.forEach { (id, name) -> if (id.isNotBlank() && ':' !in id && '|' !in id) add("s:$id:${b64(name)}") }
    }

    fun shardName(index: Int) = "$PREFIX${index}__"

    /** 列表名是否是同步分片；是则返回它的序号。 */
    fun shardIndex(name: String): Int? =
        if (name.startsWith(PREFIX) && name.endsWith("__") && name.length > PREFIX.length + 2)
            name.substring(PREFIX.length, name.length - 2).toIntOrNull()
        else null

    private fun token(f: Favorite): String? {
        val p = prefixes[f.kind] ?: return null
        val id = f.id.trim()
        return if (id.isEmpty() || '|' in id) null else "$p:$id"
    }

    fun encode(favorites: List<Favorite>, rules: Rules, updatedAt: Long): List<String> {
        val shards = mutableListOf<String>()
        var current = StringBuilder("$VERSION:$updatedAt|")
        var first = true
        for (t in (favorites.mapNotNull(::token).distinct() + ruleTokens(rules))) {
            if (!first && current.length + 1 + t.length > CHUNK) {
                shards += current.toString()
                current = StringBuilder()
                first = true
            }
            if (!first) current.append('|')
            current.append(t)
            first = false
        }
        shards += current.toString()
        return shards
    }

    /** [shards] 按序号排好；第 0 片没有合法的头部时返回 null。 */
    fun decode(shards: List<String>): Payload? {
        val head = shards.firstOrNull()?.trim() ?: return null
        if (!head.startsWith("$VERSION:")) return null
        val bar = head.indexOf('|')
        val updatedAt = head.substring(VERSION.length + 1, if (bar < 0) head.length else bar).toLongOrNull() ?: return null
        val result = LinkedHashSet<Favorite>()
        var hasRules = false
        val block = StringBuilder()
        val allow = StringBuilder()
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
