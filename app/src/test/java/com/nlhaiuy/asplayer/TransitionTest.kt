package com.nlhaiuy.asplayer

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.nlhaiuy.asplayer.ui.EmphasizedEasing
import com.nlhaiuy.asplayer.ui.EmphasizedEnd
import com.nlhaiuy.asplayer.ui.detailFadeSpec
import com.nlhaiuy.asplayer.ui.pageFadeInSpec
import com.nlhaiuy.asplayer.ui.pageFadeOutSpec
import com.nlhaiuy.asplayer.ui.LibraryKey
import com.nlhaiuy.asplayer.ui.Navigator
import com.nlhaiuy.asplayer.ui.OnlineRootKey
import com.nlhaiuy.asplayer.ui.DETAIL_FADE_MS
import com.nlhaiuy.asplayer.ui.SHARED_BOUNDS_MS
import com.nlhaiuy.asplayer.ui.TRANSITION_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 返回键统一弹 Navigation 3 返回栈：页面返回在 AppRoot、
 * 页内回退 NavigationBackHandler 完成才执行；同级四分区切换无转场，
 * 下钻进出保留缩放转场。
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
    fun emphasizedEasingPassesThroughItsJoint() {
        assertEquals(0f, EmphasizedEasing.transform(0f), 0.001f)
        assertEquals(0.4f, EmphasizedEasing.transform(0.166666f), 0.001f)
        assertEquals(1f, EmphasizedEasing.transform(1f), 0.001f)
        // 全程单调不回退
        val values = (0..100).map { EmphasizedEasing.transform(it / 100f) }
        assertTrue(values.zipWithNext().all { (a, b) -> b >= a - 0.001f })
        assertEquals(250, TRANSITION_MS)
        assertEquals(250, SHARED_BOUNDS_MS)
        assertEquals(125, DETAIL_FADE_MS)
        // 详情淡入淡出与元素同 emphasized decelerate，前段快于线性
        assertEquals(EmphasizedEnd, detailFadeSpec<Float>().easing)
        assertTrue(EmphasizedEnd.transform(0.5f) > 0.5f)
        // 普通页面淡变同曲线：淡出前 35%（87ms），淡入延迟 87ms 后 163ms
        assertEquals(EmphasizedEnd, pageFadeOutSpec().easing)
        assertEquals(87, pageFadeOutSpec().durationMillis)
        assertEquals(EmphasizedEnd, pageFadeInSpec().easing)
        assertEquals(163, pageFadeInSpec().durationMillis)
        assertEquals(87, pageFadeInSpec().delayMillis)
    }
}
