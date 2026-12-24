package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.SubtitleLoadGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 字幕加载单飞与代次（审计 14）：同曲目去重、换曲作废旧代次、失败可重试。 */
class SubtitleLoadTest {

    @Test
    fun sameTrackDedupesUntilForceOrTrackChange() {
        val gate = SubtitleLoadGate()
        val first = gate.begin("trackA")
        assertNotNull(first)
        // 播放事件反复触发同曲目：去重，不启动新加载
        assertNull(gate.begin("trackA"))
        assertTrue(gate.isCurrent(first!!, "trackA"))
        // 手动改选强制重载：新代次，旧代次作废
        val forced = gate.begin("trackA", force = true)
        assertNotNull(forced)
        assertFalse(gate.isCurrent(first, "trackA"))
        assertTrue(gate.isCurrent(forced!!, "trackA"))
        // 换曲新代次；切回旧曲目也是新代次（重新加载）
        val other = gate.begin("trackB")
        assertFalse(gate.isCurrent(forced, "trackA"))
        assertTrue(gate.isCurrent(other!!, "trackB"))
        val back = gate.begin("trackA")
        assertNotNull(back)
        assertFalse(gate.isCurrent(other, "trackB"))
    }

    @Test
    fun staleGenerationNeverCurrentForOtherTrack() {
        val gate = SubtitleLoadGate()
        val genA = gate.begin("trackA")!!
        gate.begin("trackB")
        // 旧曲目慢返回：代次与曲目双不匹配，套用前校验必拦
        assertFalse(gate.isCurrent(genA, "trackA"))
        assertFalse(gate.isCurrent(genA, "trackB"))
    }

    @Test
    fun failureClearsDedupeForRetry() {
        val gate = SubtitleLoadGate()
        val gen = gate.begin("trackA")!!
        gate.fail(gen)
        // 失败后下次播放事件可重试同曲目
        assertNotNull(gate.begin("trackA"))
        // 旧代次失败不清当前代次的去重记录
        val current = gate.begin("trackB")!!
        gate.fail(gen)
        assertNull(gate.begin("trackB"))
        assertTrue(gate.isCurrent(current, "trackB"))
        assertEquals(current, gate.begin("trackB", force = true)?.minus(1))
    }

    @Test
    fun nullTrackDedupesAndClears() {
        val gate = SubtitleLoadGate()
        val gen = gate.begin(null)
        assertNotNull(gen)
        assertNull(gate.begin(null))
        assertTrue(gate.isCurrent(gen!!, null))
        assertNotNull(gate.begin("trackA"))
    }
}
