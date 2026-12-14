package com.nlhaiuy.asplayer

import androidx.compose.animation.core.Spring
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.ui.MINI_REVEAL_VISIBILITY_THRESHOLD
import com.nlhaiuy.asplayer.ui.MiniRevealReturnSpec
import com.nlhaiuy.asplayer.ui.MiniSheetAnchor
import com.nlhaiuy.asplayer.ui.miniCollapsedAlpha
import com.nlhaiuy.asplayer.ui.miniContentAlpha
import com.nlhaiuy.asplayer.ui.miniPresence
import com.nlhaiuy.asplayer.ui.miniReveal
import com.nlhaiuy.asplayer.ui.miniSheetFlingTarget
import org.junit.Assert.assertEquals
import org.junit.Test

/** 迷你栏 sheet 落位判定与交接 alpha（Sona BottomSheet performFling / COLLAPSED_HAND_OFF 数值）。 */
class MiniSheetTest {
    private val collapsed = 98.dp
    private val expanded = 800.dp

    @Test
    fun flingVelocityWins() {
        assertEquals(MiniSheetAnchor.EXPANDED, miniSheetFlingTarget(60.dp, collapsed, expanded, 251f))
        assertEquals(MiniSheetAnchor.DISMISSED, miniSheetFlingTarget(60.dp, collapsed, expanded, -251f))
        // 已在迷你停靠点以上下甩只收回迷你栏，不 dismiss
        assertEquals(MiniSheetAnchor.COLLAPSED, miniSheetFlingTarget(300.dp, collapsed, expanded, -251f))
        assertEquals(MiniSheetAnchor.COLLAPSED, miniSheetFlingTarget(collapsed, collapsed, expanded, -251f))
    }

    @Test
    fun flingPositionMidpoints() {
        assertEquals(MiniSheetAnchor.DISMISSED, miniSheetFlingTarget(49.dp, collapsed, expanded, 0f))
        assertEquals(MiniSheetAnchor.COLLAPSED, miniSheetFlingTarget(50.dp, collapsed, expanded, 0f))
        assertEquals(MiniSheetAnchor.COLLAPSED, miniSheetFlingTarget(449.dp, collapsed, expanded, 0f))
        assertEquals(MiniSheetAnchor.EXPANDED, miniSheetFlingTarget(450.dp, collapsed, expanded, 0f))
    }

    @Test
    fun presenceAndReveal() {
        assertEquals(0f, miniPresence(0.dp, collapsed), 0.001f)
        assertEquals(0.5f, miniPresence(49.dp, collapsed), 0.001f)
        assertEquals(1f, miniPresence(300.dp, collapsed), 0.001f)
        assertEquals(0f, miniReveal(collapsed, collapsed, expanded), 0.001f)
        assertEquals(1f, miniReveal(expanded, collapsed, expanded), 0.001f)
    }

    @Test
    fun revealSnapJumpSubPixel() {
        // reveal 尾段 snap 跳变 = 阈值 × (屏高-clearance)，须不足 0.5dp；
        // 默认阈值 0.01 时约 7dp，正是返回落底卡顿一下的来源
        val jump = MINI_REVEAL_VISIBILITY_THRESHOLD * (expanded - collapsed).value
        assertEquals(true, jump < 0.5f)
    }

    @Test
    fun revealReturnSpecFasterThanExpand() {
        // 返回落底体感对齐：MediumLow（约 500ms 落定），展开保持 Low；
        // 阈值与 382 相同，snap 跳变仍亚像素
        assertEquals(Spring.StiffnessMediumLow, MiniRevealReturnSpec.stiffness, 0.001f)
        assertEquals(Spring.DampingRatioNoBouncy, MiniRevealReturnSpec.dampingRatio, 0.001f)
        assertEquals(MINI_REVEAL_VISIBILITY_THRESHOLD, MiniRevealReturnSpec.visibilityThreshold!!, 0.000001f)
    }

    @Test
    fun handOffAlpha() {
        assertEquals(1f, miniCollapsedAlpha(0f), 0.001f)
        assertEquals(0.5f, miniCollapsedAlpha(0.125f), 0.001f)
        assertEquals(0f, miniCollapsedAlpha(0.25f), 0.001f)
        assertEquals(0f, miniContentAlpha(0.25f), 0.001f)
        assertEquals(1f, miniContentAlpha(1f), 0.001f)
    }
}
