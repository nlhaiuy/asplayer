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
import org.junit.Assert.assertTrue
import org.junit.Test

/** Navigation 3 多底栈行为：各顶层独立栈、栈底返回回上一顶层、根不弹。 */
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
    fun backAtRootReturnsToPreviousTop() {
        val nav = navigator()
        nav.showTop("jp")
        assertEquals("local", nav.backToPreviousTop())
        assertEquals("local", nav.topLevel)
        // 没有上一顶层时返回 null 由系统退出
        assertNull(nav.backToPreviousTop())
    }
}
