package com.nlhaiuy.asplayer

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.nlhaiuy.asplayer.ui.LibraryKey
import com.nlhaiuy.asplayer.ui.Navigator
import com.nlhaiuy.asplayer.ui.OnlineKey
import com.nlhaiuy.asplayer.ui.OnlineWorkKey
import com.nlhaiuy.asplayer.ui.SiteKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Navigation 3 多底栈行为：各顶层独立栈、栈底返回回首页、根不弹。 */
class NavigationTest {
    private fun navigator(): Navigator {
        val stacks = mapOf<String, NavBackStack<NavKey>>(
            "local" to NavBackStack(LibraryKey),
            "asmr" to NavBackStack(OnlineKey()),
            "jp" to NavBackStack(SiteKey("jp")),
        )
        return Navigator(stacks, "local")
    }

    @Test
    fun multiStackKeepsEachStack() {
        val nav = navigator()
        nav.openOnlineWork(42)
        assertEquals("asmr", nav.topLevel)
        assertEquals(OnlineWorkKey(42), nav.top)
        nav.showTop("jp")
        nav.showTop("asmr")
        // 切回 asmr 栈原样保留，不重载
        assertEquals(OnlineWorkKey(42), nav.top)
        assertEquals(2, nav.stack.size)
    }

    @Test
    fun popAndRootBehavior() {
        val nav = navigator()
        nav.openOnlineWork(1)
        assertEquals(OnlineWorkKey(1), nav.popTop())
        assertTrue(nav.atRoot)
        // 栈底不弹根
        assertNull(nav.popTop())
        assertEquals(1, nav.stack.size)
    }

    @Test
    fun sameTopAndSameOnlineKeyDoNotRetrigger() {
        val nav = navigator()
        val marks = OnlineKey(source = "marks", progress = "marked")
        nav.replaceOnline(marks)
        assertEquals("asmr", nav.topLevel)
        // 同一目的地重复 replaceOnline / showTop 不换键、不动栈（否则每次分类切换都转场重组）
        nav.replaceOnline(OnlineKey(source = "marks", progress = "marked"))
        nav.showTop("asmr")
        assertSame(marks, nav.top)
        assertEquals(1, nav.stack.size)
    }

    @Test
    fun playlistReturnsToAllListsNotHome() {
        val nav = navigator()
        nav.replaceOnline(OnlineKey(source = "lists"))
        // 进入某个播放列表是子层级入栈，不是换掉全部列表
        nav.pushOnline(OnlineKey(source = "playlist"))
        assertEquals(2, nav.stack.size)
        assertEquals(OnlineKey(source = "playlist"), nav.popTop())
        assertEquals(OnlineKey(source = "lists"), nav.top)
        assertTrue(nav.atRoot)
        // 全部列表栈底返回才回音声库
        assertEquals("local", nav.backToHome())
    }

    @Test
    fun partitionSwitchFromPlaylistClearsSubLevel() {
        val nav = navigator()
        nav.replaceOnline(OnlineKey(source = "lists"))
        nav.pushOnline(OnlineKey(source = "playlist"))
        // 在播放列表里点快捷卡片切分区：回单层栈底，不留 lists 在下面
        nav.replaceOnline(OnlineKey(source = "discover"))
        assertEquals(listOf(OnlineKey(source = "discover")), nav.stack)
        assertTrue(nav.atRoot)
    }

    @Test
    fun backAtRootReturnsHomeNotPreviousSite() {
        val nav = navigator()
        // 访问顺序 local -> jp -> asmr：asmr 栈底返回必须回首页，
        // 不能回上一个站点 jp（日志 backToPreviousTop jp 异常）
        nav.showTop("jp")
        nav.showTop("asmr")
        assertEquals("local", nav.backToHome())
        assertEquals("local", nav.topLevel)
        // 已在本地返回 null 由系统退出
        assertNull(nav.backToHome())
    }
}
