package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.centerScrollOffset
import com.nlhaiuy.asplayer.ui.galleryPageSharedEnabled
import com.nlhaiuy.asplayer.ui.gallerySharedKey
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
    fun sharedKeyDistinguishesOwnerAndIndex() {
        assertEquals(gallerySharedKey("illust-a", 3), gallerySharedKey("illust-a", 3))
        assertNotEquals(gallerySharedKey("illust-a", 3), gallerySharedKey("illust-a", 4))
        assertNotEquals(gallerySharedKey("illust-a", 3), gallerySharedKey("cover-a", 3))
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
