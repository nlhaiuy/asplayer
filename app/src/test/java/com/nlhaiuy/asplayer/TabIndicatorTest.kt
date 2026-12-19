package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.tabSelectionFraction
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 页签色块按 Pager 连续页码逐个渐变。
 * 旧胶囊指示器按页码索引实测数组，页码超出标签数曾崩溃（v2.0.266：ArrayIndexOutOfBounds
 * length=4 index=4）；现在只做算术、不索引任何数组，越界页码只会得到 0。
 */
class TabIndicatorTest {
    @Test
    fun settledPageSelectsOnlyItsOwnTab() {
        assertEquals(1f, tabSelectionFraction(2f, 2), 0.001f)
        assertEquals(0f, tabSelectionFraction(2f, 1), 0.001f)
        assertEquals(0f, tabSelectionFraction(2f, 3), 0.001f)
    }

    @Test
    fun midSwipeFadesOneTabOutAndTheNeighbourIn() {
        assertEquals(0.5f, tabSelectionFraction(2.5f, 2), 0.001f)
        assertEquals(0.5f, tabSelectionFraction(2.5f, 3), 0.001f)
        assertEquals(0.75f, tabSelectionFraction(2.25f, 2), 0.001f)
        assertEquals(0.25f, tabSelectionFraction(2.25f, 3), 0.001f)
        // 其他页签不受影响
        assertEquals(0f, tabSelectionFraction(2.5f, 0), 0.001f)
        assertEquals(0f, tabSelectionFraction(2.5f, 4), 0.001f)
    }

    @Test
    fun fadeOutAndFadeInAlwaysSumToOne() {
        for (step in 0..20) {
            val page = 1f + step / 20f
            assertEquals(1f, tabSelectionFraction(page, 1) + tabSelectionFraction(page, 2), 0.001f)
        }
    }

    @Test
    fun clickAcrossSeveralPagesLightsTabsOnTheWayOnlyBriefly() {
        // 从第 0 页点第 3 页，Pager 连续划过 0→3：途中每个页签最多亮一瞬，任何时刻总和不超过 1
        for (step in 0..30) {
            val page = step / 10f
            val sum = (0..3).sumOf { tabSelectionFraction(page, it).toDouble() }
            assertEquals(1.0, sum, 0.001)
        }
    }

    @Test
    fun outOfRangeAndNanPagesNeverSelectOrCrash() {
        // 标签数刚切换而 Pager 页码还停在旧值：页码超出标签数，只是没有页签被点亮
        assertEquals(0f, tabSelectionFraction(4f, 3), 0.001f)
        assertEquals(0f, tabSelectionFraction(9f, 0), 0.001f)
        assertEquals(0f, tabSelectionFraction(-3f, 0), 0.001f)
        assertEquals(0f, tabSelectionFraction(Float.NaN, 0), 0.001f)
    }
}
