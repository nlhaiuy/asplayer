package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.CoverSeedAction
import com.nlhaiuy.asplayer.core.CoverSeedDecision
import org.junit.Assert.assertEquals
import org.junit.Test

/** 冷启动封面色：恢复未落定时未知状态不发布中间主题色，落定后才确认回退。 */
class CoverSeedDecisionTest {

    private fun decide(
        enabled: Boolean = true,
        resolved: Boolean = true,
        settled: Boolean = true,
        hasTrack: Boolean = true,
        hasVideo: Boolean = false,
        coverUri: String? = "file:///cover.jpg",
    ) = CoverSeedDecision.decide(enabled, resolved, settled, hasTrack, hasVideo, coverUri)

    @Test fun coldStartUnknownRetainsPersistedSeed() {
        // MediaController 已连接（resolved）但队列还没恢复：曲目/封面暂空不是确认无封面
        assertEquals(CoverSeedAction.RETAIN, decide(settled = false, hasTrack = false, coverUri = null))
        assertEquals(CoverSeedAction.RETAIN, decide(resolved = false, settled = false, hasTrack = false, coverUri = null))
        assertEquals(CoverSeedAction.RETAIN, decide(settled = false, coverUri = null))
    }

    @Test fun settledAbsenceClearsToFallback() {
        assertEquals(CoverSeedAction.CLEAR, decide(hasTrack = false, coverUri = null))
        assertEquals(CoverSeedAction.CLEAR, decide(hasVideo = true))
        assertEquals(CoverSeedAction.CLEAR, decide(coverUri = null))
    }

    @Test fun settledCoverLoads() {
        assertEquals(CoverSeedAction.LOAD, decide())
    }

    @Test fun disabledRetainsSeedForReenable() {
        assertEquals(CoverSeedAction.RETAIN, decide(enabled = false, hasTrack = false, coverUri = null))
    }
}
