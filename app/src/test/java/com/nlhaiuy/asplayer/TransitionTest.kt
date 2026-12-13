package com.nlhaiuy.asplayer

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.nlhaiuy.asplayer.ui.LibraryKey
import com.nlhaiuy.asplayer.ui.Navigator
import com.nlhaiuy.asplayer.ui.OnlineKey
import com.nlhaiuy.asplayer.ui.PREDICTIVE_TARGET_SCALE
import com.nlhaiuy.asplayer.ui.TRANSITION_MS
import com.nlhaiuy.asplayer.ui.predictiveScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 返回手势统一 Navigation 3 内置机制：页面返回 NavDisplay 弹栈、
 * 页内回退 NavigationBackHandler 完成才执行；栈底回首页规则回归。
 */
class TransitionTest {
    @Test
    fun rootBackGoesHomeOnlyFromNonLocal() {
        val stacks = mapOf(
            "local" to NavBackStack<NavKey>(LibraryKey),
            "asmr" to NavBackStack<NavKey>(OnlineKey()),
        )
        val navigator = Navigator(stacks, "asmr")
        assertEquals("local", navigator.rootBackTarget)
        assertEquals("local", navigator.backToHome())
        assertNull(navigator.rootBackTarget)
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
