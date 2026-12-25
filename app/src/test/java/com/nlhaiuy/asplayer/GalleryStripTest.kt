package com.nlhaiuy.asplayer

import androidx.compose.animation.EnterExitState
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.ui.GALLERY_MORPH_CLOSE_MS
import com.nlhaiuy.asplayer.ui.GALLERY_MORPH_OPEN_MS
import com.nlhaiuy.asplayer.ui.GALLERY_MORPH_RISE_MS
import com.nlhaiuy.asplayer.ui.GalleryMorphGateState
import com.nlhaiuy.asplayer.ui.galleryBackdropAlpha
import com.nlhaiuy.asplayer.ui.galleryChromeAlpha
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
}
