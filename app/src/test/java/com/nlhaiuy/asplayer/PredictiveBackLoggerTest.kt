package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.PredictiveBackLogger
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 预测返回诊断采样：首个事件必记，progress 变化 ≥0.02 或 touchX
 * 变化 ≥24px 才记；进度恒 0 且 touchX 不变时只记首个事件，
 * 汇总 maxProgress=0 即系统未给进度。
 */
class PredictiveBackLoggerTest {
    @Test
    fun constantZeroProgressSamplesOnce() {
        val logger = PredictiveBackLogger()
        assertTrue(logger.onProgress("页面", 0f, 10f, 500f, 0))
        repeat(20) {
            assertFalse(logger.onProgress("页面", 0f, 10f, 500f, 0))
        }
        logger.onFinished("页面", completed = true)
    }

    @Test
    fun progressStepsSampled() {
        val logger = PredictiveBackLogger()
        var sampled = 0
        for (i in 0..50) {
            if (logger.onProgress("页面", i / 50f, 10f + i, 500f, 0)) sampled++
        }
        // 0→1 每 0.02 一档；浮点误差可能隔档采样，至少采到一半档位
        assertTrue(sampled in 25..51)
        logger.onFinished("页面", completed = true)
    }

    @Test
    fun touchMovementSamplesEvenWithoutProgress() {
        val logger = PredictiveBackLogger()
        assertTrue(logger.onProgress("表单", 0f, 0f, 500f, 0))
        assertFalse(logger.onProgress("表单", 0f, 10f, 500f, 0))
        assertTrue(logger.onProgress("表单", 0f, 30f, 500f, 0))
        logger.onFinished("表单", completed = false)
    }

    @Test
    fun newGestureResetsSampling() {
        val logger = PredictiveBackLogger()
        assertTrue(logger.onProgress("页面", 0.5f, 100f, 500f, 0))
        logger.onFinished("页面", completed = true)
        assertTrue(logger.onProgress("页面", 0.5f, 100f, 500f, 0))
        logger.onFinished("页面", completed = true)
    }
}
