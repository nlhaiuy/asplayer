package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.update.ReleaseCandidate
import com.nlhaiuy.asplayer.update.selectChannelRelease
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 双渠道更新：测试版预发布不打扰正式版；正式发布只含正式包，测试版跳过它认自己的预发布。 */
class UpdateChannelTest {

    private fun betaPre(code: Int) = ReleaseCandidate(
        tag = "v2.0.${code - 100}",
        prerelease = true,
        draft = false,
        assets = listOf("asplayer-test-$code.apk" to "https://example.com/asplayer-test-$code.apk"),
    )

    private fun stableRelease(code: Int) = ReleaseCandidate(
        tag = "v2.0.${code - 100}",
        prerelease = false,
        draft = false,
        assets = listOf(
            "asplayer-$code.apk" to "https://example.com/asplayer-$code.apk",
        ),
    )

    @Test
    fun stableSkipsBetaPrerelease() {
        val picked = selectChannelRelease(listOf(betaPre(470), stableRelease(465)), isBeta = false)
        assertEquals(465, picked?.versionCode)
        assertEquals("https://example.com/asplayer-465.apk", picked?.url)
    }

    @Test
    fun stableSeesNothingWhenOnlyPrereleases() {
        assertNull(selectChannelRelease(listOf(betaPre(470), betaPre(469)), isBeta = false))
    }

    @Test
    fun betaPicksNewestPrerelease() {
        val picked = selectChannelRelease(listOf(betaPre(470), stableRelease(465)), isBeta = true)
        assertEquals(470, picked?.versionCode)
        assertEquals("https://example.com/asplayer-test-470.apk", picked?.url)
    }

    @Test
    fun betaSkipsStableOnlyRelease() {
        val picked = selectChannelRelease(listOf(stableRelease(471), betaPre(470)), isBeta = true)
        assertEquals(470, picked?.versionCode)
        assertEquals("https://example.com/asplayer-test-470.apk", picked?.url)
    }

    @Test
    fun draftIsSkippedByBothChannels() {
        val draft = stableRelease(472).copy(draft = true)
        assertEquals(465, selectChannelRelease(listOf(draft, stableRelease(465)), isBeta = false)?.versionCode)
        assertNull(selectChannelRelease(listOf(draft, stableRelease(465)), isBeta = true))
    }
}
