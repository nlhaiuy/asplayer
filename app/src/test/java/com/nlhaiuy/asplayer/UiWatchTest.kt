package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.diagnostics.AnomalyDetector
import com.nlhaiuy.asplayer.diagnostics.UiProblem
import com.nlhaiuy.asplayer.diagnostics.summarizeUiEvents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiWatchTest {
    private val stuck = UiProblem("k", "卡住", holdMs = 1_000)

    @Test
    fun reportsOnlyAfterItPersistsAndOnlyOnce() {
        val detector = AnomalyDetector()
        assertTrue(detector.evaluate(0, listOf(stuck)).isEmpty())
        assertTrue(detector.evaluate(999, listOf(stuck)).isEmpty())
        assertEquals(listOf(stuck), detector.evaluate(1_000, listOf(stuck)))
        assertTrue(detector.evaluate(120_000, listOf(stuck)).isEmpty())
    }

    @Test
    fun interruptionRestartsTheClockAndCooldownLimitsRepeats() {
        val detector = AnomalyDetector(cooldownMs = 10_000)
        detector.evaluate(0, listOf(stuck))
        detector.evaluate(500, emptyList())
        detector.evaluate(600, listOf(stuck))
        assertTrue(detector.evaluate(1_100, listOf(stuck)).isEmpty())
        assertEquals(1, detector.evaluate(1_600, listOf(stuck)).size)
        detector.evaluate(2_000, emptyList())
        detector.evaluate(3_000, listOf(stuck))
        assertTrue(detector.evaluate(5_000, listOf(stuck)).isEmpty())
        assertEquals(1, detector.evaluate(11_600, listOf(stuck)).size)
    }

    @Test
    fun summaryCountsByTag() {
        val summary = summarizeUiEvents(
            listOf(
                "10:00:00.000 页面栈: 顶层=local [LibraryKey]",
                "10:00:01.000 掉帧: UI 耗时 32 ms",
                "10:00:02.000 掉帧: UI 耗时 80 ms",
                "10:00:03.000 异常: 胶囊没对准",
                "10:00:04.000 触摸: (1,1)→(1,1)",
            )
        )
        assertEquals("页面栈变化 1 次，返回手势记录 0 条，触摸 1 次，掉帧 2 次（最长 80 ms），异常 1 条", summary.first())
        assertEquals(3, summary.size)
    }
}
