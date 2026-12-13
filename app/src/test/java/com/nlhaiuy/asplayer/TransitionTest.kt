package com.nlhaiuy.asplayer

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.nlhaiuy.asplayer.ui.LibraryKey
import com.nlhaiuy.asplayer.ui.Navigator
import com.nlhaiuy.asplayer.ui.OnlineKey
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
}
