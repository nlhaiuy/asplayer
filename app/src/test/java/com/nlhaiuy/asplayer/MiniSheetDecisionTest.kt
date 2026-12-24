package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.MiniSheetAction
import com.nlhaiuy.asplayer.core.MiniSheetDecision
import org.junit.Assert.assertEquals
import org.junit.Test

/** 冷启动迷你栏：恢复未落定时未知状态不落空位，落定后首次直接在位。 */
class MiniSheetDecisionTest {

    @Test fun coldStartUnknownWaits() {
        // 控制器已连接但队列还没恢复：曲目暂空不是确认无曲目，sheet 不动
        assertEquals(
            MiniSheetAction.WAIT,
            MiniSheetDecision.decide(restoreSettled = false, sheetPlaced = false, hasTrack = false),
        )
        assertEquals(
            MiniSheetAction.WAIT,
            MiniSheetDecision.decide(restoreSettled = false, sheetPlaced = false, hasTrack = true),
        )
    }

    @Test fun settledFirstPlacementSnaps() {
        assertEquals(
            MiniSheetAction.SNAP,
            MiniSheetDecision.decide(restoreSettled = true, sheetPlaced = false, hasTrack = true),
        )
        assertEquals(
            MiniSheetAction.SNAP,
            MiniSheetDecision.decide(restoreSettled = true, sheetPlaced = false, hasTrack = false),
        )
    }

    @Test fun afterPlacementSlides() {
        assertEquals(
            MiniSheetAction.SLIDE_IN,
            MiniSheetDecision.decide(restoreSettled = true, sheetPlaced = true, hasTrack = true),
        )
        assertEquals(
            MiniSheetAction.SLIDE_OUT,
            MiniSheetDecision.decide(restoreSettled = true, sheetPlaced = true, hasTrack = false),
        )
    }
}
