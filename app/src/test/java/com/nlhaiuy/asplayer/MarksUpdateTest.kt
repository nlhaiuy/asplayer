package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.OnlineMarks
import com.nlhaiuy.asplayer.core.OnlinePlaylist
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 标记变化立刻增删列表成员的判定逻辑：成员变更派生（落盘合并见 MemberListsTest）。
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
}
