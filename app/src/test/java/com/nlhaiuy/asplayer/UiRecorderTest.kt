package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.diagnostics.UiRecorder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UiRecorderTest {
    @Before
    fun on() {
        UiRecorder.enabled = true
        UiRecorder.clear()
    }

    @After
    fun off() {
        UiRecorder.enabled = false
    }

    @Test
    fun keepsOnlyTheLastThirtySeconds() {
        UiRecorder.add(1_000, "t", "旧")
        UiRecorder.add(20_000, "t", "中")
        UiRecorder.add(40_000, "t", "新")
        val lines = UiRecorder.snapshot(now = 40_000)
        assertEquals(2, lines.size)
        assertTrue(lines.first().endsWith("t: 中"))
        assertTrue(UiRecorder.snapshot(now = 100_000).isEmpty())
    }

    @Test
    fun capsEntryCount() {
        repeat(UiRecorder.MAX_ENTRIES + 10) { UiRecorder.add(1_000, "t", "$it") }
        val lines = UiRecorder.snapshot(now = 1_000)
        assertEquals(UiRecorder.MAX_ENTRIES, lines.size)
        assertTrue(lines.first().endsWith("t: 10"))
    }

    @Test
    fun disabledDoesNotEvaluateOrKeepAnything() {
        UiRecorder.add(System.currentTimeMillis(), "t", "x")
        UiRecorder.enabled = false
        var evaluated = false
        UiRecorder.record("t") { evaluated = true; "y" }
        assertTrue(!evaluated)
        assertTrue(UiRecorder.snapshot().isEmpty())
    }
}
