package com.nlhaiuy.asplayer.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Baseline Profile 生成器：关键路径 = 冷启动到首屏 + 列表滚动。
 * 生成命令：./gradlew :app:generateBaselineProfile（CI 的 baseline-profile workflow 亦可手动触发）。
 * 目标包名按 flavor 取 applicationId（stable 正式版 / beta .test），规则合并进 main 共用。
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun startup() = baselineProfileRule.collect(
        packageName = PACKAGE_NAME,
        includeInStartupProfile = true,
    ) {
        startActivityAndWait()
        device.wait(Until.hasObject(By.pkg(PACKAGE_NAME).depth(0)), 10_000)
        device.waitForIdle()
    }

    @Test
    fun listScroll() = baselineProfileRule.collect(
        packageName = PACKAGE_NAME,
    ) {
        startActivityAndWait()
        device.waitForIdle()
        // 首屏列表上下滚动，覆盖网格组合/图片加载路径；无网络时空状态滚动同样有效
        repeat(3) {
            device.swipe(
                device.displayWidth / 2, device.displayHeight * 3 / 4,
                device.displayWidth / 2, device.displayHeight / 4, 12,
            )
            device.waitForIdle()
        }
        repeat(2) {
            device.swipe(
                device.displayWidth / 2, device.displayHeight / 4,
                device.displayWidth / 2, device.displayHeight * 3 / 4, 12,
            )
            device.waitForIdle()
        }
    }

    private companion object {
        const val PACKAGE_NAME = BuildConfig.TARGET_PACKAGE
    }
}
