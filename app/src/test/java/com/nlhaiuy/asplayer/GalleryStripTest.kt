package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.centerScrollOffset
import com.nlhaiuy.asplayer.ui.galleryPageSharedEnabled
import com.nlhaiuy.asplayer.ui.gallerySharedKey
import androidx.compose.animation.EnterExitState
import com.nlhaiuy.asplayer.ui.isItemFullyVisible
import com.nlhaiuy.asplayer.ui.overlayTransitionActive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 详情缩略图条跟随查看器翻页：LazyRow animateScrollToItem 居中偏移
 * （首尾钳制由框架做），以及共享元素键与当前页启用判定。
 * 以 thumbSize 104dp、密度 3（thumb 312px）、视口 1080px 为例。
 */
class GalleryStripTest {
    @Test
    fun centerOffsetPushesItemToMiddle() {
        // 居中余量 (1080-312)/2=384，偏移取负把条目推向居中
        assertEquals(-384, centerScrollOffset(viewportPx = 1080, itemPx = 312))
        // 条目与视口等宽时不偏移
        assertEquals(0, centerScrollOffset(viewportPx = 312, itemPx = 312))
    }

    @Test
    fun invalidInputsNoOffset() {
        assertEquals(0, centerScrollOffset(viewportPx = 0, itemPx = 312))
        assertEquals(0, centerScrollOffset(viewportPx = 1080, itemPx = 0))
    }

    @Test
    fun fullyVisibleItemDoesNotScroll() {
        // 视口 1080、条目 312：中间完整可见
        assertTrue(isItemFullyVisible(offsetPx = 384, sizePx = 312, viewportPx = 1080))
        // 首张贴起始边、末张贴结束边都算完整可见
        assertTrue(isItemFullyVisible(offsetPx = 0, sizePx = 312, viewportPx = 1080))
        assertTrue(isItemFullyVisible(offsetPx = 768, sizePx = 312, viewportPx = 1080))
    }

    @Test
    fun partiallyVisibleOrOffscreenScrolls() {
        // 左侧被切掉一部分
        assertFalse(isItemFullyVisible(offsetPx = -100, sizePx = 312, viewportPx = 1080))
        // 右侧超出视口
        assertFalse(isItemFullyVisible(offsetPx = 900, sizePx = 312, viewportPx = 1080))
        // 完全屏外
        assertFalse(isItemFullyVisible(offsetPx = 2000, sizePx = 312, viewportPx = 1080))
        assertFalse(isItemFullyVisible(offsetPx = -500, sizePx = 312, viewportPx = 1080))
        // 尺寸/视口未就绪不算可见，照常滚动
        assertFalse(isItemFullyVisible(offsetPx = 0, sizePx = 0, viewportPx = 1080))
        assertFalse(isItemFullyVisible(offsetPx = 0, sizePx = 312, viewportPx = 0))
    }

    @Test
    fun sharedKeyDistinguishesOwnerAndIndex() {
        assertEquals(gallerySharedKey("illust-a", 3), gallerySharedKey("illust-a", 3))
        assertNotEquals(gallerySharedKey("illust-a", 3), gallerySharedKey("illust-a", 4))
        assertNotEquals(gallerySharedKey("illust-a", 3), gallerySharedKey("cover-a", 3))
    }

    @Test
    fun overlayActiveFromFirstEnterFrame() {
        // 点开首帧 isRunning 未翻真，但 PreEnter->Visible 已不同：启用配对
        assertTrue(overlayTransitionActive(false, EnterExitState.PreEnter, EnterExitState.Visible))
        // 返回首帧 Visible->PostExit：启用
        assertTrue(overlayTransitionActive(false, EnterExitState.Visible, EnterExitState.PostExit))
        // 转场运行中：启用
        assertTrue(overlayTransitionActive(true, EnterExitState.Visible, EnterExitState.Visible))
        // 稳态打开/关闭：禁用，翻页不误飞行
        assertFalse(overlayTransitionActive(false, EnterExitState.Visible, EnterExitState.Visible))
        assertFalse(overlayTransitionActive(false, EnterExitState.PostExit, EnterExitState.PostExit))
    }

    @Test
    fun onlyCurrentPageEnabledDuringTransition() {
        // 转场中当前页启用
        assertTrue(galleryPageSharedEnabled(transitionRunning = true, page = 2, currentPage = 2))
        // 相邻页禁用防串扰
        assertFalse(galleryPageSharedEnabled(transitionRunning = true, page = 3, currentPage = 2))
        // 稳态打开禁用：翻页时源缩略图切换不误触发飞行
        assertFalse(galleryPageSharedEnabled(transitionRunning = false, page = 2, currentPage = 2))
    }
}
