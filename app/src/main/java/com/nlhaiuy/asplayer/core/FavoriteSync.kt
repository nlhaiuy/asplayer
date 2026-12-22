package com.nlhaiuy.asplayer.core

import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater

/** 要跟账号同步的“规则”：黑名单、白名单词条文本。系列收藏只存本地，不进同步。 */
data class Rules(
    val block: String = "",
    val allow: String = "",
    val series: Map<String, String> = emptyMap(),
)

/**
 * OR-Set 同步条目：集合里的一项（标签/社团/声优收藏、黑白名单的标签/社团/声优词条）。
 * 键形如 `f:t:<数字id>`、`b:c:<数字id>`、`a:v:<uuid>`：标签、社团存 ASMRONE 数字 id，
 * 声优存 uuid，黑白名单与收藏同存法。还没解析到 id 的本地词条键为 `b:t?=<小写名>`，
 * 只留本地桶、不进云端，等目录解析到 id 后自动转成 id 条目同步。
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
    /** 键规范化后的条目：旧版名字键归一（迁移期墓碑匹配），新 id 键原样。 */
    fun normalized() = copy(key = normalizeKey(key))

    companion object {
        private val typedToken = Regex("""^\$-?(tag|va|circle|kw|code):([^$]*)\$""")

        /** 规范化条目键。旧版黑白名单名字键（b:$tag:名$ 等）大小写/排除标记/id 后缀归一。 */
        fun normalizeKey(key: String): String {
            if (!key.startsWith("b:") && !key.startsWith("a:")) return key
            val token = key.drop(2)
            val m = typedToken.matchEntire(token) ?: return key
            val name = m.groupValues[2].substringBefore('\u001F').trim().lowercase()
            return key.take(2) + "\$${m.groupValues[1]}:$name\$"
        }

        /**
         * 逐条合并：同键取 [at] 大者；同毫秒添加胜（add-wins）；
         * 同毫秒同存活态值不同取字典序大者——确定性裁决，两台设备收敛不乒乓。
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

        private val kindPrefix = mapOf("tag" to "t", "circle" to "c", "va" to "v")

        /**
         * 当前收藏+黑白名单快照转条目。只认标签/声优/社团：普通关键词、系列收藏不进同步；
         * 词条带 id（文本里 \u001F 后缀）按 id 建键，没 id 的建本地待解析键（值存原名）。
         */
        fun fromSnapshot(favorites: List<Favorite>, rules: Rules, at: Long): List<SyncEntry> = buildList {
            favorites.forEach { f ->
                val p = kindPrefix[f.kind] ?: return@forEach
                if (f.id.isNotBlank()) add(SyncEntry("f:$p:${f.id}", at = at))
            }
            fun terms(text: String, set: String) {
                SearchSyntax.parse(text).forEach { term ->
                    val p = kindPrefix[term.kind] ?: return@forEach
                    val id = term.id?.takeIf { it.isNotBlank() }
                    if (id != null) add(SyncEntry("$set:$p:$id", at = at))
                    else add(SyncEntry("$set:$p?=${term.value.lowercase()}", term.value, at))
                }
            }
            terms(rules.block, "b")
            terms(rules.allow, "a")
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
 * 存活条目还原黑白名单文本（词条带 \u001F id 后缀，设置页显示时剥掉）。
 * 给了 [previous]（本地现文本）时保持本地原顺序与原写法，云端新增的按时间戳追加；
 * 名字从 previous 同 id 词条取，取不到先用 `#id` 占位，等目录加载后补名。
 * 系列收藏不进同步，原样保留 previous 的。
 */
fun rulesOf(entries: Collection<SyncEntry>, previous: Rules? = null): Rules {
    val alive = entries.filter { !it.removed }.map { it.normalized() }
    val kindName = mapOf("t" to "tag", "c" to "circle", "v" to "va")
    fun ordered(set: String, before: String?): String {
        val mine = alive.filter { it.key.startsWith("$set:") }
        val byKey = mine.associateBy { it.key }
        fun keyOf(term: Term): String? {
            val p = mapOf("tag" to "t", "circle" to "c", "va" to "v")[term.kind] ?: return null
            val id = term.id?.takeIf { it.isNotBlank() }
            return if (id != null) "$set:$p:$id" else "$set:$p?=${term.value.lowercase()}"
        }
        val kept = SearchSyntax.tokens(before.orEmpty())
            .filter { token -> SearchSyntax.parse(token).firstOrNull()?.let { keyOf(it) in byKey } == true }
            .distinctBy { token -> SearchSyntax.parse(token).firstOrNull()?.let { keyOf(it) } }
        val keptKeys = kept.mapNotNull { token -> SearchSyntax.parse(token).firstOrNull()?.let { keyOf(it) } }.toSet()
        val added = mine.filter { it.key !in keptKeys }
            .sortedWith(compareBy({ it.at }, { it.key }))
            .mapNotNull { e ->
                val rest = e.key.drop(2)
                val p = rest.substringBefore(':').substringBefore('?')
                val kind = kindName[p] ?: return@mapNotNull null
                if ("?=" in rest) SearchSyntax.token(kind, e.value.ifBlank { rest.substringAfter("?=") })
                else SearchSyntax.token(kind, "#${rest.substringAfter(':')}", rest.substringAfter(':'))
            }
        return (kept + added).joinToString(" ")
    }
    return Rules(
        block = ordered("b", previous?.block),
        allow = ordered("a", previous?.allow),
        series = previous?.series ?: emptyMap(),
    )
}

/**
 * 云端存储格式 v4：私享播放列表描述分片，列表名 `__APP_SYNC_0__`……，单片最多 480 字。
 * 条目按结构化二进制打包（类型字节 + 数字 id 变长编码 / 声优 16 字节 uuid + 时间戳差值），
 * 按键哈希分桶，每桶 DEFLATE 压缩后 Base64URL 进一片；第 0 片 `v4:<base36 时间戳>|` 开头，
 * 末片附 `|h:<CRC32>` 校验整组，分片写一半被读到时校验失败、整次同步作废重试。
 * 旧格式 v2/v3 不读：选组时识别为待覆盖的旧分片，新格式直接写覆盖。
 * 未知更新版本中止同步不覆盖。本地待解析词条、系列、关键词不进云端（见 [syncable]）。
 */
object FavoriteCodec {
    const val PREFIX = "__APP_SYNC_"
    const val CHUNK = 480

    fun shardName(index: Int) = "$PREFIX${index}__"

    fun shardIndex(name: String): Int? =
        if (name.startsWith(PREFIX) && name.endsWith("__") && name.length > PREFIX.length + 2)
            name.substring(PREFIX.length, name.length - 2).toIntOrNull()
        else null

    /** 能进云端的条目：收藏/黑白名单的标签、社团数字 id 与声优 uuid。其余只留本地。 */
    fun syncable(entries: Collection<SyncEntry>): List<SyncEntry> =
        SyncEntry.merge(entries, emptyList()).filter { parseKey(it.key) != null }

    private class ParsedKey(val set: Int, val kind: Int, val numericId: Long, val uuid: UUID?)

    /** 键解析：set 0收藏/1黑/2白，kind 0标签/1社团/2声优；不合格式返回 null（本地条目）。 */
    private fun parseKey(key: String): ParsedKey? {
        val parts = key.split(":", limit = 3)
        if (parts.size != 3) return null
        val set = when (parts[0]) { "f" -> 0; "b" -> 1; "a" -> 2; else -> return null }
        val kind = when (parts[1]) { "t" -> 0; "c" -> 1; "v" -> 2; else -> return null }
        return if (kind == 2) {
            val uuid = runCatching { UUID.fromString(parts[2]) }.getOrNull() ?: return null
            ParsedKey(set, kind, 0, uuid)
        } else {
            val id = parts[2].toLongOrNull()?.takeIf { it >= 0 } ?: return null
            ParsedKey(set, kind, id, null)
        }
    }

    private fun keyOf(set: Int, kind: Int, numericId: Long, uuid: UUID?): String {
        val s = arrayOf("f", "b", "a")[set]
        val k = arrayOf("t", "c", "v")[kind]
        return "$s:$k:${uuid?.toString() ?: numericId}"
    }

    // ---- 二进制打包 ----

    private fun ByteArrayOutputStream.varint(value: Long) {
        var v = value
        while (true) {
            val b = (v and 0x7F).toInt()
            v = v ushr 7
            if (v == 0L) { write(b); return }
            write(b or 0x80)
        }
    }

    private class Reader(private val bytes: ByteArray) {
        var pos = 0
        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                if (pos >= bytes.size) throw IllegalStateException("sync payload truncated")
                val b = bytes[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
                if (shift > 63) throw IllegalStateException("sync payload corrupt")
            }
        }
        fun byte(): Int {
            if (pos >= bytes.size) throw IllegalStateException("sync payload truncated")
            return bytes[pos++].toInt() and 0xFF
        }
        fun bytes(n: Int): ByteArray {
            if (pos + n > bytes.size) throw IllegalStateException("sync payload truncated")
            return bytes.copyOfRange(pos, pos + n).also { pos += n }
        }
        fun done() = pos == bytes.size
    }

    /** 一桶条目打包：条目数、基准时间戳，逐条类型字节+id/uuid+与上一条的时间戳差值。 */
    private fun packBucket(entries: List<SyncEntry>): ByteArray {
        val sorted = entries.sortedWith(compareBy({ it.at }, { it.key }))
        val out = ByteArrayOutputStream()
        out.varint(sorted.size.toLong())
        var prev = sorted.firstOrNull()?.at ?: 0L
        out.varint(prev)
        for (e in sorted) {
            val p = parseKey(e.key)!!
            out.write((p.set shl 4) or (p.kind shl 1) or if (e.removed) 1 else 0)
            if (p.uuid != null) {
                val buf = java.nio.ByteBuffer.allocate(16)
                buf.putLong(p.uuid.mostSignificantBits); buf.putLong(p.uuid.leastSignificantBits)
                out.write(buf.array())
            } else out.varint(p.numericId)
            out.varint(e.at - prev)
            prev = e.at
        }
        return out.toByteArray()
    }

    private fun unpackBucket(bytes: ByteArray): List<SyncEntry> {
        val reader = Reader(bytes)
        val count = reader.varint()
        if (count > 100_000) throw IllegalStateException("sync payload corrupt")
        var at = reader.varint()
        val result = ArrayList<SyncEntry>(count.toInt())
        repeat(count.toInt()) {
            val type = reader.byte()
            val set = type ushr 4
            val kind = (type ushr 1) and 0x7
            val removed = type and 1 == 1
            if (set > 2 || kind > 2) throw IllegalStateException("sync payload corrupt")
            val uuid: UUID?
            val numericId: Long
            if (kind == 2) {
                val buf = java.nio.ByteBuffer.wrap(reader.bytes(16))
                uuid = UUID(buf.long, buf.long); numericId = 0
            } else {
                uuid = null; numericId = reader.varint()
            }
            at += reader.varint()
            result += SyncEntry(keyOf(set, kind, numericId, uuid), at = at, removed = removed)
        }
        if (!reader.done()) throw IllegalStateException("sync payload corrupt")
        return result
    }

    private fun deflate(bytes: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        deflater.setInput(bytes); deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
        deflater.end()
        return out.toByteArray()
    }

    private fun inflate(bytes: ByteArray): ByteArray {
        val inflater = Inflater(true)
        inflater.setInput(bytes)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n == 0) throw IllegalStateException("sync payload corrupt")
            out.write(buf, 0, n)
            if (out.size() > 4_000_000) throw IllegalStateException("sync payload corrupt")
        }
        inflater.end()
        return out.toByteArray()
    }

    private fun b64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    private fun unb64(text: String) = Base64.getUrlDecoder().decode(text)
    private fun crc(text: String): String {
        val c = CRC32(); c.update(text.toByteArray(Charsets.UTF_8)); return c.value.toString(36)
    }

    /**
     * v4 编码：按键哈希分桶，每桶压缩成一片；桶装不下就加桶重排。
     * 一条增删只改它所在的那一片（桶数不变时），不移动其他分片。
     */
    fun encodeEntries(entries: List<SyncEntry>, updatedAt: Long): List<String> {
        val syncable = syncable(entries)
        val head = "v4:${updatedAt.toString(36)}|"
        if (syncable.isEmpty()) return listOf(head + "|h:" + crc(""))
        // 按打包体积估桶数（声优 uuid 16 字节最贵），免得逐桶试到装下为止碎片太多
        val estBytes = syncable.sumOf { if (it.key[2] == 'v') 20 else 6 }
        var buckets = maxOf(1, estBytes / 300)
        while (true) {
            val grouped = Array(buckets) { mutableListOf<SyncEntry>() }
            syncable.forEach { grouped[(it.key.hashCode() and Int.MAX_VALUE) % buckets] += it }
            val payloads = grouped.map { b64(deflate(packBucket(it))) }
            val check = "|h:" + crc(payloads.joinToString("|"))
            val shards = payloads.mapIndexed { i, payload ->
                (if (i == 0) head else "") + payload + if (i == payloads.lastIndex) check else ""
            }
            if (shards.all { it.length <= CHUNK } || buckets >= syncable.size) return shards
            buckets++
        }
    }

    /**
     * 解码云端分片为条目。空组返回 null（云端无数据/旧格式待覆盖）；
     * 校验失败抛 [IllegalStateException]，未知更新版本抛 [UnknownSyncVersionException]。
     */
    fun decodeEntries(shards: List<String>): List<SyncEntry>? {
        if (shards.isEmpty()) return null
        val head = shards.first().trim()
        if (!head.startsWith("v4:")) throw UnknownSyncVersionException(head.substringBefore('|').take(16))
        val payloads = shards.mapIndexed { i, raw ->
            var text = raw.trim()
            if (i == 0) {
                val bar = text.indexOf('|')
                if (bar < 0) throw IllegalStateException("sync shards incomplete")
                text = text.substring(bar + 1)
            }
            if (i == shards.lastIndex) {
                val bar = text.lastIndexOf("|h:")
                if (bar < 0) throw IllegalStateException("sync shards incomplete")
                text = text.substring(0, bar)
            }
            text
        }
        val last = shards.last().trim()
        val check = last.substringAfterLast("|h:", "")
        if (check.isEmpty() || check != crc(payloads.joinToString("|"))) {
            throw IllegalStateException("sync shards mixed")
        }
        if (payloads.all { it.isEmpty() }) return emptyList()
        return payloads.filter { it.isNotEmpty() }
            .flatMap { unpackBucket(inflate(unb64(it))) }
            .sortedBy { it.key }
    }

    /** 云端是未知更新版本格式：中止同步，绝不覆盖。 */
    class UnknownSyncVersionException(head: String) :
        IllegalStateException("sync data version unknown: $head")

    /** 分片选组结果：[descriptions] 按序号排好的有效组，[extraCount] 是组外多余/重复分片数（待清理）。 */
    class Selection(val descriptions: List<String>, val extraCount: Int)

    /**
     * 从可能含重复序号、残留尾片的分片里选出校验通过的一组。
     * 第 0 片只有旧格式 v2/v3：返回空组并把全部分片算作待清理，调用方以本地整组覆盖。
     * 第 0 片是未知更新版本抛 [UnknownSyncVersionException]；缺第 0 片抛错，不当无数据覆盖。
     */
    fun selectShards(candidates: List<Pair<Int, String>>): Selection {
        if (candidates.isEmpty()) return Selection(emptyList(), 0)
        val byIndex = candidates.groupBy({ it.first }, { it.second.trim() })
            .mapValues { it.value.distinct() }
        val heads = byIndex[0] ?: throw IllegalStateException("sync shards missing head")
        if (heads.none { it.startsWith("v4:") }) {
            if (heads.all { it.startsWith("v2:") || it.startsWith("v3:") }) {
                return Selection(emptyList(), candidates.size)
            }
            throw UnknownSyncVersionException(heads.first().substringBefore('|').take(16))
        }
        val maxIndex = byIndex.keys.max()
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
}
