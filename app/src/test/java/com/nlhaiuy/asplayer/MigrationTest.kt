package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.OnlineNode
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.data.SiteShelfRow
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 迁移与容错解析：旧 JSON 导入 Room 的行往返、坏数据不拖垮整表。 */
class MigrationTest {
    @Test
    fun siteShelfRowRoundTrip() {
        val post = SitePost("k1", "https://example.com/1", "标题", "2026-01-01", "RJ1", "声优", "社团", "cover", true, progress = "listening")
        val row = SiteShelfRow.of("jp", "favorites", 3, post)
        assertEquals(post, row.toPost())
        assertEquals(3, row.pos)
    }

    @Test
    fun legacyShelfJsonParsesAndFiltersBad() {
        val json = """[{"key":"a","url":"https://e/1","title":"t","date":"","code":null,"cv":null,"circle":null,"cover":null,"adult":false},
        {"key":"","url":"","title":"bad","date":"","code":null,"cv":null,"circle":null,"cover":null,"adult":false}]"""
        val posts = AppJson.decodeFromString<List<SitePost>>(json)
            .filter { it.key.isNotBlank() && it.url.isNotBlank() }
        assertEquals(1, posts.size)
        assertEquals("a", posts[0].key)
    }

    @Test
    fun badNodeDoesNotEmptyTree() {
        val json = """[{"title":"01","type":"audio","mediaStreamUrl":"https://e/1.mp3","size":"123","duration":3723.45},
        {"title":123,"type":"audio"}]"""
        val nodes = OnlineNode.parse(json)
        assertTrue(nodes.isNotEmpty())
    }
}
