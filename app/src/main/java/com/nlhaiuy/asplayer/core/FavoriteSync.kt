package com.nlhaiuy.asplayer.core

/**
 * 标签收藏的云端存储格式：把收藏写进私享播放列表的“描述”里，列表名为 `__APP_SYNC_0__`、`__APP_SYNC_1__`……
 *
 * 第 0 片以 `v2:<秒级时间戳>|` 开头，后面是用 `|` 隔开的站内编号：`c:社团`、`v:声优`、`t:标签`。
 * 站内描述上限 500 字，单片最多 480 字，按完整条目切开；收藏变少时多出的尾片由调用方删掉。
 */
object FavoriteCodec {
    const val PREFIX = "__APP_SYNC_"
    const val CHUNK = 480
    private const val VERSION = "v2"
    private val prefixes = mapOf("circle" to "c", "va" to "v", "tag" to "t")

    /** 云端只存编号，名字由调用方用站内目录补回。 */
    class Payload(val updatedAt: Long, val favorites: List<Favorite>)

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

    fun encode(favorites: List<Favorite>, updatedAt: Long): List<String> {
        val shards = mutableListOf<String>()
        var current = StringBuilder("$VERSION:$updatedAt|")
        var first = true
        for (t in favorites.mapNotNull(::token).distinct()) {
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
        shards.forEachIndexed { i, raw ->
            val text = raw.trim()
            val body = if (i == 0) (if (bar < 0) "" else head.substring(bar + 1)) else text
            body.split('|').forEach { t ->
                val kind = prefixes.entries.firstOrNull { t.startsWith(it.value + ":") }?.key ?: return@forEach
                val id = t.substring(2).trim()
                if (id.isNotEmpty()) result += Favorite(kind, "", id)
            }
        }
        return Payload(updatedAt, result.toList())
    }
}
