package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.runPredictiveBack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 预测性返回回归：转场用 Navigation 3 官方默认（不手配缩放参数），
 * 页内返回手势确认完成才执行动作，取消留在当前页。
 */
class TransitionTest {
    @Test
    fun predictiveBackRunsActionOnlyOnCompletion() = runBlocking {
        var actions = 0
        runPredictiveBack(flow { emit(0.5f); emit(1f) }) { actions++ }
        assertEquals(1, actions)
    }

    @Test
    fun predictiveBackCancelKeepsCurrentPage() = runBlocking {
        var actions = 0
        runPredictiveBack(flow<Float> { emit(0.3f); throw CancellationException() }) { actions++ }
        assertEquals(0, actions)
    }

    @Test
    fun predictiveBackProgressDrivesAndReboundsOnCancel() = runBlocking {
        val seen = mutableListOf<Float>()
        runPredictiveBack(flow<Float> { emit(0.3f); emit(0.6f); throw CancellationException() }, seen::add) {}
        assertEquals(listOf(0.3f, 0.6f, 0f), seen)
    }
}
