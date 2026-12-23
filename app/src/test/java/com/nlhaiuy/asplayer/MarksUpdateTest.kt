package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.OnlineMarks
import com.nlhaiuy.asplayer.core.OnlinePlaylist
import com.nlhaiuy.asplayer.data.PageKeyRow
import com.nlhaiuy.asplayer.data.pageKeyAfterMembership
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 标记变化立刻增删列表成员的判定逻辑：成员变更、计数同步、翻页衔接。
 */
class MarksUpdateTest {

    private val marked = OnlinePlaylist("10", "__SYS_PLAYLIST_MARKED", 3)
    private val liked = OnlinePlaylist("11", "__SYS_PLAYLIST_LIKED", 2)
    private val custom = OnlinePlaylist("12", "自选", 5)

    @Test fun progressChangeMovesMembershipBetweenTiers() {
        assertEquals(
            listOf(
                ListMembershipChange("marks|marked", member = false),
                ListMembershipChange("marks|listening", member = true),
            ),
            progressMembershipChanges("marked", "listening"),
        )
        assertEquals(
            listOf(ListMembershipChange("marks|marked", member = true)),
            progressMembershipChanges(null, "marked"),
        )
        assertEquals(
            listOf(ListMembershipChange("marks|marked", member = false)),
            progressMembershipChanges("marked", null),
        )
        assertEquals(emptyList<ListMembershipChange>(), progressMembershipChanges("marked", "marked"))
        assertEquals(emptyList<ListMembershipChange>(), progressMembershipChanges(null, null))
    }

    @Test fun favoriteChangeAlsoUpdatesFavCache() {
        // 收藏是系统标记列表：pl|<编号> 与 fav 两份缓存都要增删
        assertEquals(
            listOf(
                ListMembershipChange("pl|10", member = true),
                ListMembershipChange("fav", member = true),
            ),
            listMembershipChanges(marked, member = true),
        )
        assertEquals(
            listOf(ListMembershipChange("pl|12", member = false)),
            listMembershipChanges(custom, member = false),
        )
    }

    @Test fun membershipChangesDiffsWholeMarks() {
        val old = OnlineMarks(
            progress = "marked",
            lists = listOf(marked to false, liked to true, custom to true),
        )
        val new = OnlineMarks(
            progress = "listened",
            lists = listOf(marked to true, liked to true, custom to false),
        )
        assertEquals(
            listOf(
                ListMembershipChange("marks|marked", member = false),
                ListMembershipChange("marks|listened", member = true),
                ListMembershipChange("pl|10", member = true),
                ListMembershipChange("fav", member = true),
                ListMembershipChange("pl|12", member = false),
            ),
            membershipChanges(old, new),
        )
        assertEquals(emptyList<ListMembershipChange>(), membershipChanges(old, old))
    }

    @Test fun progressCountsAdjustInPlace() {
        val counts = mapOf("marked" to 3, "listening" to 2)
        assertEquals(
            mapOf("marked" to 2, "listening" to 3),
            progressCountsAfterChanges(counts, progressMembershipChanges("marked", "listening")),
        )
        assertEquals(
            mapOf("marked" to 4, "listening" to 2),
            progressCountsAfterChanges(counts, progressMembershipChanges(null, "marked")),
        )
        assertEquals(
            mapOf("marked" to 2, "listening" to 2),
            progressCountsAfterChanges(counts, progressMembershipChanges("marked", null)),
        )
    }

    @Test fun progressCountsUnknownTierNotInvented() {
        val counts = mapOf("marked" to 3)
        assertEquals(counts, progressCountsAfterChanges(counts, progressMembershipChanges("marked", "marked")))
        assertEquals(
            mapOf("marked" to 2),
            progressCountsAfterChanges(counts, progressMembershipChanges("marked", "listening")),
        )
        assertEquals(
            emptyMap<String, Int>(),
            progressCountsAfterChanges(emptyMap(), progressMembershipChanges(null, "marked")),
        )
    }

    @Test fun playlistCountsAdjustOnceForFavorite() {
        val playlists = listOf(marked, liked, custom)
        // fav 与 pl|10 是同一份收藏，只计一次
        assertEquals(
            listOf(marked.copy(count = 4), liked, custom),
            playlistsAfterChanges(playlists, listMembershipChanges(marked, member = true)),
        )
        assertEquals(
            listOf(marked, liked, custom.copy(count = 4)),
            playlistsAfterChanges(playlists, listMembershipChanges(custom, member = false)),
        )
        assertNull(playlistsAfterChanges(null, listMembershipChanges(custom, member = true)))
    }

    // ---- 翻页衔接：已取回 40 条（两页）、总数 60、下一页第 3 页 ----

    private fun row(nextPage: Int = 3, fetched: Int = 40, total: Int = 60, end: Boolean = false) =
        PageKeyRow("key", nextPage, fetched, total, updatedAt = 1L, end = end)

    @Test fun pageKeyAfterAddKeepsAppendBoundary() {
        // 加入：总数加一，下一页/已取回不动，追加页首条与已缓存末条重复被忽略、不漏条
        assertEquals(row(total = 61), pageKeyAfterMembership(row(), added = true, wasCached = false))
        // 已到底加入：仍到底，本地行就是全部成员
        assertEquals(
            row(nextPage = 2, fetched = 15, total = 16, end = true),
            pageKeyAfterMembership(row(nextPage = 2, fetched = 15, total = 15, end = true), true, false),
        )
        // 缓存已有残留行时加入只移表头，进度不动
        assertEquals(row(), pageKeyAfterMembership(row(), added = true, wasCached = true))
    }

    @Test fun pageKeyAfterRemoveCachedRefetchesBoundaryPage() {
        // 移除已缓存行：回退一页重取边界，补回移进已取回范围的那一条
        assertEquals(
            row(nextPage = 2, fetched = 20, total = 59),
            pageKeyAfterMembership(row(), added = false, wasCached = true),
        )
        // 只取过第一页时回退到第一页，追加按第一页原子替换
        assertEquals(
            row(nextPage = 1, fetched = 0, total = 59),
            pageKeyAfterMembership(row(nextPage = 2, fetched = 20), added = false, wasCached = true),
        )
        // 已到底移除：总数与已取回各减一
        assertEquals(
            row(nextPage = 2, fetched = 14, total = 14, end = true),
            pageKeyAfterMembership(row(nextPage = 2, fetched = 15, total = 15, end = true), false, true),
        )
    }

    @Test fun pageKeyAfterRemoveUncachedOnlyDropsTotal() {
        // 成员在未取回范围：已取回内容不受影响，只总数减一
        assertEquals(
            row(total = 59),
            pageKeyAfterMembership(row(), added = false, wasCached = false),
        )
    }
}
