package com.nlhaiuy.asplayer.core

import java.util.Base64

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
 * 规则的云端存储格式，和标签收藏同一套办法：写进私享播放列表的“描述”，列表名为 `__APP_RULES_0__`、`__APP_RULES_1__`……
 *
 * 全文是 `r1:<秒级时间戳>|<Base64URL(JSON)>`，按 480 字切片（Base64 只有 ASCII，不怕被站内裁掉首尾空白）。
 * 收藏标签的分片 `__APP_SYNC_n__` 互不影响。
 */
object RulesCodec {
    const val PREFIX = "__APP_RULES_"
    const val CHUNK = 480
    private const val VERSION = "r1"

    class Payload(val updatedAt: Long, val rules: Rules)

    fun shardName(index: Int) = "$PREFIX${index}__"

    fun shardIndex(name: String): Int? =
        if (name.startsWith(PREFIX) && name.endsWith("__") && name.length > PREFIX.length + 2)
            name.substring(PREFIX.length, name.length - 2).toIntOrNull()
        else null

    fun encode(rules: Rules, updatedAt: Long): List<String> {
        val json = Json.write(mapOf("b" to rules.block, "a" to rules.allow, "s" to rules.series))
        val body = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray(Charsets.UTF_8))
        return "$VERSION:$updatedAt|$body".chunked(CHUNK)
    }

    /** [shards] 按序号排好；格式不对返回 null。 */
    fun decode(shards: List<String>): Payload? = runCatching {
        val text = shards.joinToString("") { it.trim() }
        if (!text.startsWith("$VERSION:")) return null
        val bar = text.indexOf('|')
        if (bar < 0) return null
        val at = text.substring(VERSION.length + 1, bar).toLong()
        val json = String(Base64.getUrlDecoder().decode(text.substring(bar + 1)), Charsets.UTF_8)
        val map = Json.parse(json).obj() ?: return null
        val series = map["s"].obj()?.entries?.mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }?.toMap().orEmpty()
        Payload(at, Rules(map.str("b").orEmpty(), map.str("a").orEmpty(), series))
    }.getOrNull()
}
