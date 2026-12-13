package com.nlhaiuy.asplayer

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.nlhaiuy.asplayer.ui.FADE_IN_MS
import com.nlhaiuy.asplayer.ui.FADE_OUT_MS
import com.nlhaiuy.asplayer.ui.LibraryKey
import com.nlhaiuy.asplayer.ui.Navigator
import com.nlhaiuy.asplayer.ui.OnlineRootKey
import com.nlhaiuy.asplayer.ui.TRANSITION_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 返回手势统一 Navigation 3 内置机制：页面返回 NavDisplay 弹栈、
 * 页内回退 NavigationBackHandler 完成才执行；同级四分区切换无转场，
 * 下钻进出为 300ms 缩放，淡出与淡入前后错开。
 */
class TransitionTest {
    @Test
    fun partitionSwitchIsInstantDrillDownIsNot() {
        val stacks = mapOf(
            "local" to NavBackStack<NavKey>(LibraryKey),
            "asmr" to NavBackStack<NavKey>(OnlineRootKey),
        )
        val navigator = Navigator(stacks, "local")
        navigator.showTop("asmr")
        assertTrue(navigator.instantTransition)
        navigator.clearInstantTransition()
        // 跨分区下钻（系列跳转进详情）保留转场
        navigator.showTop("local", instant = false)
        assertFalse(navigator.instantTransition)
        navigator.openOnlineWork(1)
        assertFalse(navigator.instantTransition)
    }

    @Test
    fun fadeThroughDoesNotOverlap() {
        // 旧页面淡完新页面才淡入，两段合起来正好是整个转场时长
        assertEquals(300, TRANSITION_MS)
        assertEquals(105, FADE_OUT_MS)
        assertEquals(TRANSITION_MS, FADE_OUT_MS + FADE_IN_MS)
    }
}
