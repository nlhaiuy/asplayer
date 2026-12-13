package com.nlhaiuy.asplayer

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.nlhaiuy.asplayer.ui.LibraryKey
import com.nlhaiuy.asplayer.ui.Navigator
import com.nlhaiuy.asplayer.ui.OnlineRootKey
import com.nlhaiuy.asplayer.ui.PREDICTIVE_TARGET_SCALE
import com.nlhaiuy.asplayer.ui.TRANSITION_MS
import com.nlhaiuy.asplayer.ui.predictiveScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 返回手势统一 Navigation 3 内置机制：页面返回 NavDisplay 弹栈、
 * 页内回退 NavigationBackHandler 完成才执行；同级四分区切换无转场，
 * 下钻进出保留 300ms 缩放（前进/按钮 0.96、预测性 0.92、无淡入淡出）。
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
    fun predictiveScaleFollowsGestureLinearly() {
        // 轻划只缩一点、松手取消逆向弹回同一路径，长划到目标缩放
        assertEquals(1f, predictiveScale(0f), 0.001f)
        assertEquals(0.992f, predictiveScale(0.1f), 0.001f)
        assertEquals(PREDICTIVE_TARGET_SCALE, predictiveScale(1f), 0.001f)
        assertEquals(PREDICTIVE_TARGET_SCALE, predictiveScale(2f), 0.001f)
        assertEquals(300, TRANSITION_MS)
    }
}
