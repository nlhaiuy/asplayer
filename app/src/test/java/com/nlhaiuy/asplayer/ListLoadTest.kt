package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.ListLoad
import com.nlhaiuy.asplayer.ui.listLoadOf
import org.junit.Assert.assertEquals
import org.junit.Test

/** 列表加载类型：同一时刻最多一种，首次加载、刷新、追加各对应一个指示器。 */
class ListLoadTest {
    @Test
    fun firstLoadWithoutContentIsInitial() {
        assertEquals(ListLoad.Initial, listLoadOf(hasItems = false, replacing = true, appending = false, userPulled = false))
    }

    @Test
    fun reloadWithContentIsRefresh() {
        assertEquals(ListLoad.Refresh, listLoadOf(hasItems = true, replacing = true, appending = false, userPulled = false))
        assertEquals(ListLoad.Refresh, listLoadOf(hasItems = true, replacing = true, appending = false, userPulled = true))
    }

    @Test
    fun pullOnEmptyListIsRefreshNotInitial() {
        assertEquals(ListLoad.Refresh, listLoadOf(hasItems = false, replacing = true, appending = false, userPulled = true))
    }

    @Test
    fun appendOnlyWhenNotReplacing() {
        assertEquals(ListLoad.Append, listLoadOf(hasItems = true, replacing = false, appending = true, userPulled = false))
        // 刷新和追加同时在跑时只算刷新，底部不再叠一个转圈
        assertEquals(ListLoad.Refresh, listLoadOf(hasItems = true, replacing = true, appending = true, userPulled = false))
    }

    @Test
    fun idleIsNone() {
        assertEquals(ListLoad.None, listLoadOf(hasItems = true, replacing = false, appending = false, userPulled = false))
        assertEquals(ListLoad.None, listLoadOf(hasItems = false, replacing = false, appending = false, userPulled = false))
    }
}
