package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.OnlineMarks
import com.nlhaiuy.asplayer.core.OnlinePlaylist
import com.nlhaiuy.asplayer.core.OnlineWork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 标记变化立刻增删列表成员的判定逻辑：成员变更、计数同步、事件叠加层与锚定。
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

    // ---- 成员事件叠加层：单条增删套快照，不失效分页源 ----

    private fun work(id: Long) = OnlineWork(
        id = id, title = "w$id", code = "RJ$id", circle = null, voices = emptyList(),
        tags = emptyList(), release = null, downloads = 0, rating = 0.0, ratingCount = 0,
        hasSubtitle = false, durationSec = 0, editions = emptyList(),
    )

    @Test fun overlayAddPrependsAndRemoveFilters() {
        val snapshot = listOf(work(1), work(2), work(3))
        var overlay = overlayAfter(MembershipOverlay(), work(9), 9, member = true)
        assertEquals(listOf(9L, 1L, 2L, 3L), applyOverlay(snapshot, overlay).map { it?.id })
        assertEquals(1, overlay.delta)
        overlay = overlayAfter(overlay, work(2), 2, member = false)
        assertEquals(listOf(9L, 1L, 3L), applyOverlay(snapshot, overlay).map { it?.id })
        assertEquals(0, overlay.delta)
        // 回滚（反向事件）恢复原样
        overlay = overlayAfter(overlay, work(2), 2, member = true)
        overlay = overlayAfter(overlay, work(9), 9, member = false)
        assertEquals(listOf(1L, 2L, 3L), applyOverlay(snapshot, overlay).map { it?.id })
    }

    @Test fun overlayAddAlreadyInSnapshotNotDuplicated() {
        val snapshot = listOf(work(1), work(2))
        val overlay = overlayAfter(MembershipOverlay(), work(2), 2, member = true)
        assertEquals(listOf(1L, 2L), applyOverlay(snapshot, overlay).map { it?.id })
    }

    @Test fun overlayKeepsPlaceholders() {
        val snapshot = listOf(work(1), null, work(3))
        val overlay = overlayAfter(MembershipOverlay(), work(1), 1, member = false)
        assertEquals(listOf(null, 3L), applyOverlay(snapshot, overlay).map { it?.id })
        assertEquals(snapshot, applyOverlay(snapshot, null))
    }

    @Test fun anchorFollowsWorkIdentity() {
        // 视口上方移除一张：锚点下标减一，界面按新下标对齐画面不动
        assertEquals(1, anchorIndexOf(listOf(1L, 3L, 4L), anchorId = 3L))
        // 表头插入：锚点下标加一
        assertEquals(3, anchorIndexOf(listOf(9L, 1L, 2L, 3L), anchorId = 3L))
        // 锚点本身被移除：不补偿
        assertEquals(-1, anchorIndexOf(listOf(1L, 2L), anchorId = 3L))
        assertEquals(-1, anchorIndexOf(listOf(1L, 2L), anchorId = null))
    }
}
