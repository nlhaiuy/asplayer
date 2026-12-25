package com.nlhaiuy.asplayer

import androidx.compose.animation.EnterExitState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.ui.GALLERY_MORPH_CLOSE_MS
import com.nlhaiuy.asplayer.ui.GALLERY_MORPH_OPEN_MS
import com.nlhaiuy.asplayer.ui.GALLERY_MORPH_RISE_MS
import com.nlhaiuy.asplayer.ui.GalleryGridState
import com.nlhaiuy.asplayer.ui.GalleryHostState
import com.nlhaiuy.asplayer.ui.GalleryMorphGateState
import com.nlhaiuy.asplayer.ui.GalleryViewerState
import com.nlhaiuy.asplayer.core.FileTree
import com.nlhaiuy.asplayer.core.UiText
import com.nlhaiuy.asplayer.ui.galleryBackdropAlpha
import com.nlhaiuy.asplayer.ui.galleryChromeAlpha
import com.nlhaiuy.asplayer.ui.galleryFittedSize
import com.nlhaiuy.asplayer.ui.galleryMorphOpening
import com.nlhaiuy.asplayer.ui.galleryMorphDurationMs
import com.nlhaiuy.asplayer.ui.galleryRadiusDurationMs
import com.nlhaiuy.asplayer.ui.gallerySharedKey
import com.nlhaiuy.asplayer.ui.resolveGalleryRadius
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ImageMorph 机制纯函数：同 key、开长关短、圆角成对、chrome/backdrop
 * alpha、morph gate 排队。数值照 compose-lab MorphDimens。
 */
class GalleryStripTest {
    @Test
    fun sharedKeyDistinguishesOwnerAndIndex() {
        assertEquals(gallerySharedKey("illust-a", 3), gallerySharedKey("illust-a", 3))
        assertNotEquals(gallerySharedKey("illust-a", 3), gallerySharedKey("illust-a", 4))
        assertNotEquals(gallerySharedKey("illust-a", 3), gallerySharedKey("cover-a", 3))
    }

    @Test
    fun morphOpensLongerThanItCloses() {
        assertEquals(500, GALLERY_MORPH_OPEN_MS)
        assertEquals(400, GALLERY_MORPH_CLOSE_MS)
        assertEquals(GALLERY_MORPH_OPEN_MS, galleryMorphDurationMs(opening = true))
        assertEquals(GALLERY_MORPH_CLOSE_MS, galleryMorphDurationMs(opening = false))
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
    fun morphOpeningJudgedByAreaNotWidth() {
        // 封面源 360x270 打开到 3:4 竖图 fitted 360x480：宽不变面积变大
        assertTrue(galleryMorphOpening(Rect(0f, 0f, 360f, 270f), Rect(0f, 160f, 360f, 640f)))
        // 关闭反向
        assertFalse(galleryMorphOpening(Rect(0f, 160f, 360f, 640f), Rect(0f, 0f, 360f, 270f)))
        // 条源 104x104 打开到 4:3 fitted 360x270
        assertTrue(galleryMorphOpening(Rect(0f, 0f, 104f, 104f), Rect(0f, 265f, 360f, 535f)))
    }

    @Test
    fun pairedCornersRiseFastAndFallWithOpen() {
        // 关闭：源端进入 0→12 上升、查看器退出 0→12 上升，都快跑
        assertEquals(
            GALLERY_MORPH_RISE_MS,
            galleryRadiusDurationMs(entering = true, rest = 12.dp, counterpart = 0.dp),
        )
        assertEquals(
            GALLERY_MORPH_RISE_MS,
            galleryRadiusDurationMs(entering = false, rest = 0.dp, counterpart = 12.dp),
        )
        // 打开：源端退出 12→0 下降、查看器进入 12→0 下降，骑打开 bounds
        assertEquals(
            GALLERY_MORPH_OPEN_MS,
            galleryRadiusDurationMs(entering = false, rest = 12.dp, counterpart = 0.dp),
        )
        assertEquals(
            GALLERY_MORPH_OPEN_MS,
            galleryRadiusDurationMs(entering = true, rest = 0.dp, counterpart = 12.dp),
        )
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
    fun chromeAndBackdropAlphaFollowMorph() {
        assertEquals(0f, galleryChromeAlpha(0.46f), 0.001f)
        assertEquals(0f, galleryChromeAlpha(0.65f), 0.001f)
        assertEquals(0.5f, galleryChromeAlpha(0.825f), 0.001f)
        assertEquals(1f, galleryChromeAlpha(1f), 0.001f)
        assertEquals(0.5f, galleryBackdropAlpha(0.5f, closing = false), 0.001f)
        assertEquals(1f, galleryBackdropAlpha(1f, closing = true), 0.001f)
        assertEquals(0.5f, galleryBackdropAlpha(0.75f, closing = true), 0.001f)
        assertEquals(0f, galleryBackdropAlpha(0.5f, closing = true), 0.001f)
    }

    @Test
    fun morphGateQueuesWhileHolding() {
        val gate = GalleryMorphGateState()
        val ran = mutableListOf<String>()
        assertTrue(gate.request { ran.add("open") })
        ran.add("open")
        assertFalse(gate.request { ran.add("close") })
        assertFalse(gate.request { ran.add("close-latest") })
        val next = gate.complete()
        assertTrue(gate.holding)
        next?.invoke()
        assertEquals(listOf("open", "close-latest"), ran)
        assertNull(gate.complete())
        assertFalse(gate.holding)
        assertTrue(gate.request { ran.add("open-again") })
    }

    @Test
    fun hostSingleStateOpenCloseSameFlip() {
        val host = GalleryHostState()
        assertFalse(host.anyVisible)
        val viewer = GalleryViewerState("illust-a", 2, "u2", 5, 12.dp)
        host.openViewer(viewer)
        // 源端与宿主读同一状态：打开即同帧隐藏同 owner 源端
        assertTrue(host.isViewerOpen("illust-a"))
        assertFalse(host.isViewerOpen("cover-a"))
        assertTrue(host.anyVisible)
        host.closeViewer()
        assertNull(host.viewer)
        assertFalse(host.isViewerOpen("illust-a"))
        assertFalse(host.anyVisible)
    }

    @Test
    fun hostGridStaysUnderViewer() {
        val host = GalleryHostState()
        val grid = GalleryGridState("gallery-a", FileTree.ImageGroup("f", UiText.Raw("g"), listOf("u0", "u1")))
        host.openGrid(grid)
        host.openViewer(GalleryViewerState("gallery-a", 1, "u1", 2, 8.dp))
        assertEquals(grid, host.grid)
        host.closeViewer()
        // 关查看器不关网格，缩回网格当前张
        assertEquals(grid, host.grid)
        assertTrue(host.anyVisible)
        host.closeGrid()
        assertFalse(host.anyVisible)
    }
}
