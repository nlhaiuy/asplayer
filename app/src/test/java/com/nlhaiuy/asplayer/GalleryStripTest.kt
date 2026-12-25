package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.centerScrollOffset
import com.nlhaiuy.asplayer.ui.galleryViewerSharedIndex
import com.nlhaiuy.asplayer.ui.gallerySharedKey
import com.nlhaiuy.asplayer.ui.isItemFullyVisible
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 详情缩略图条跟随查看器翻页：LazyRow animateScrollToItem 居中偏移
 * （首尾钳制由框架做），以及共享元素键与查看器根容器落点下标。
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
    fun viewerRootKeyFollowsSettledPage() {
        // 根容器 key 只跟已落定页：翻页后关闭缩回当前张，相邻页不配对
        assertEquals(2, galleryViewerSharedIndex(settledPage = 2, pageCount = 5))
        assertEquals(0, galleryViewerSharedIndex(settledPage = 0, pageCount = 5))
        assertEquals(4, galleryViewerSharedIndex(settledPage = 4, pageCount = 5))
        // 页数变化/空列表时钳到合法下标，根容器键不越界
        assertEquals(4, galleryViewerSharedIndex(settledPage = 9, pageCount = 5))
        assertEquals(0, galleryViewerSharedIndex(settledPage = 3, pageCount = 0))
    }
}
