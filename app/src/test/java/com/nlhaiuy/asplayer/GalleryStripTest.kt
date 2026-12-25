package com.nlhaiuy.asplayer

import androidx.compose.animation.EnterExitState
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.ui.GALLERY_FADE_MS
import com.nlhaiuy.asplayer.ui.GALLERY_MORPH_MS
import com.nlhaiuy.asplayer.ui.GalleryGridState
import com.nlhaiuy.asplayer.ui.GalleryHostState
import com.nlhaiuy.asplayer.ui.GalleryViewerState
import com.nlhaiuy.asplayer.core.FileTree
import com.nlhaiuy.asplayer.core.UiText
import com.nlhaiuy.asplayer.ui.galleryFittedSize
import com.nlhaiuy.asplayer.ui.galleryRadiusDurationMs
import com.nlhaiuy.asplayer.ui.gallerySharedKey
import com.nlhaiuy.asplayer.ui.galleryCenterScrollOffset
import com.nlhaiuy.asplayer.ui.galleryClampPage
import com.nlhaiuy.asplayer.ui.galleryGridCellDp
import com.nlhaiuy.asplayer.ui.galleryItemFullyVisible
import com.nlhaiuy.asplayer.ui.galleryCellPx
import com.nlhaiuy.asplayer.ui.galleryThumbDecodePx
import com.nlhaiuy.asplayer.ui.resolveGalleryRadius
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 查看器共享形变纯函数：同 key、形变/淡变时长、圆角成对、宿主单
 * 状态。时长林原定 250/125。MorphGate/stagedChrome 已删，不再测。
 */
class GalleryStripTest {
    @Test
    fun sharedKeyDistinguishesOwnerAndIndex() {
        assertEquals(gallerySharedKey("illust-a", 3), gallerySharedKey("illust-a", 3))
        assertNotEquals(gallerySharedKey("illust-a", 3), gallerySharedKey("illust-a", 4))
        assertNotEquals(gallerySharedKey("illust-a", 3), gallerySharedKey("cover-a", 3))
    }

    @Test
    fun morphAndFadeDurations() {
        assertEquals(250, GALLERY_MORPH_MS)
        assertEquals(125, GALLERY_FADE_MS)
    }

    @Test
    fun fittedSizeFitsWholeImage() {
        // 4:3 横图在 360x800 容器：宽贴边，高按比例，上下留背景
        val (w1, h1) = galleryFittedSize(360f, 800f, 4f / 3f)
        assertEquals(360f, w1, 0.01f)
        assertEquals(270f, h1, 0.01f)
        // 3:4 竖图：宽贴边（360 < 800*0.75），高 480
        val (w2, h2) = galleryFittedSize(360f, 800f, 3f / 4f)
        assertEquals(360f, w2, 0.01f)
        assertEquals(480f, h2, 0.01f)
        // 9:20 竖图：高贴边，左右留背景
        val (w3, h3) = galleryFittedSize(360f, 800f, 9f / 20f)
        assertEquals(360f, w3, 0.01f)
        assertEquals(800f, h3, 0.01f)
        // 方图：短边贴边
        val (w4, h4) = galleryFittedSize(360f, 800f, 1f)
        assertEquals(360f, w4, 0.01f)
        assertEquals(360f, h4, 0.01f)
        // 极端横图 10:1 与极端竖图 1:10 都完整落在容器内
        val (w5, h5) = galleryFittedSize(360f, 800f, 10f)
        assertEquals(360f, w5, 0.01f)
        assertEquals(36f, h5, 0.01f)
        val (w6, h6) = galleryFittedSize(360f, 800f, 0.1f)
        assertEquals(80f, w6, 0.01f)
        assertEquals(800f, h6, 0.01f)
        // 横屏容器 800x360 装 4:3：高贴边
        val (w7, h7) = galleryFittedSize(800f, 360f, 4f / 3f)
        assertEquals(480f, w7, 0.01f)
        assertEquals(360f, h7, 0.01f)
        // 比例未知/非法：回容器尺寸走全屏 Fit 兜底
        assertEquals(360f to 800f, galleryFittedSize(360f, 800f, null))
        assertEquals(360f to 800f, galleryFittedSize(360f, 800f, 0f))
        assertEquals(360f to 800f, galleryFittedSize(360f, 800f, Float.NaN))
    }


    @Test
    fun pairedCornersMatchMorphDuration() {
        assertEquals(GALLERY_MORPH_MS, galleryRadiusDurationMs())
    }

    @Test
    fun preMorphRadiusUntilMatchFound() {
        assertEquals(
            12.dp,
            resolveGalleryRadius(
                isMatchFound = false,
                currentState = EnterExitState.PreEnter,
                animated = 0.dp,
                rest = 0.dp,
                preMorph = 12.dp,
            ),
        )
        assertEquals(
            6.dp,
            resolveGalleryRadius(
                isMatchFound = true,
                currentState = EnterExitState.PreEnter,
                animated = 6.dp,
                rest = 0.dp,
                preMorph = 12.dp,
            ),
        )
        assertEquals(
            0.dp,
            resolveGalleryRadius(
                isMatchFound = false,
                currentState = EnterExitState.Visible,
                animated = 6.dp,
                rest = 0.dp,
                preMorph = 12.dp,
            ),
        )
    }

    @Test
    fun hostSingleStateOpenCloseSameFlip() {
        val host = GalleryHostState()
        assertFalse(host.anyVisible)
        val viewer = GalleryViewerState("illust-a", 2, listOf("u0", "u1", "u2", "u3", "u4"), 12.dp)
        host.openViewer(viewer)
        // 源端与宿主读同一状态：打开即同帧隐藏同 owner 源端
        assertTrue(host.isViewerOpen("illust-a"))
        assertFalse(host.isViewerOpen("cover-a"))
        assertTrue(host.anyVisible)
        assertEquals(2, host.viewerIndex)
        host.updateViewerIndex(4)
        assertEquals(4, host.viewerIndex)
        host.updateViewerIndex(99)
        assertEquals(4, host.viewerIndex)
        host.closeViewer()
        assertNull(host.viewer)
        assertNull(host.viewerIndex)
        assertFalse(host.isViewerOpen("illust-a"))
        assertFalse(host.anyVisible)
    }

    @Test
    fun hostGridStaysUnderViewer() {
        val host = GalleryHostState()
        val grid = GalleryGridState("gallery-a", FileTree.ImageGroup("f", UiText.Raw("g"), listOf("u0", "u1")))
        host.openGrid(grid)
        host.openViewer(GalleryViewerState("gallery-a", 1, listOf("u0", "u1"), 8.dp))
        assertEquals(grid, host.grid)
        host.closeViewer()
        // 关查看器不关网格，缩回网格当前张
        assertEquals(grid, host.grid)
        assertTrue(host.anyVisible)
        host.closeGrid()
        assertFalse(host.anyVisible)
    }

    @Test
    fun thumbDecodePxCoversCell() {
        // 格子实际像素：插画条 104dp、density 3 为 312px；网格 412dp 屏格宽约126.7dp
        assertEquals(312, galleryCellPx(104f, 3f))
        assertEquals(380f / 3f, galleryGridCellDp(412f), 0.01f)
        assertEquals(380, galleryCellPx(galleryGridCellDp(412f), 3f))
        assertEquals(1, galleryCellPx(0f, 3f))
        assertEquals(1, galleryCellPx(104f, Float.NaN))
        // 解码边长 = 格子像素 2 倍超采样（条/本地/52dp 分组预览/网格同原则）
        assertEquals(624, galleryThumbDecodePx(104f, 3f))
        assertEquals(576, galleryThumbDecodePx(96f, 3f))
        assertEquals(312, galleryThumbDecodePx(52f, 3f))
        assertEquals(760, galleryThumbDecodePx(galleryGridCellDp(412f), 3f))
        assertEquals(2, galleryThumbDecodePx(0f, 3f))
    }

    @Test
    fun followScrollDecision() {
        // 完整可见不滚；部分可见/屏外滚
        assertTrue(galleryItemFullyVisible(100, 312, 0, 1080))
        assertTrue(galleryItemFullyVisible(768, 312, 0, 1080))
        assertFalse(galleryItemFullyVisible(800, 312, 0, 1080))
        assertFalse(galleryItemFullyVisible(-50, 312, 0, 1080))
        assertFalse(galleryItemFullyVisible(2000, 312, 0, 1080))
        // 居中 offset 为负：(1080-312)/2=384
        assertEquals(-384, galleryCenterScrollOffset(1080, 312))
        assertEquals(0, galleryCenterScrollOffset(300, 312))
    }

    @Test
    fun clampPageBounds() {
        assertEquals(0, galleryClampPage(-1, 5))
        assertEquals(4, galleryClampPage(9, 5))
        assertEquals(2, galleryClampPage(2, 5))
        assertEquals(0, galleryClampPage(3, 0))
    }
}
