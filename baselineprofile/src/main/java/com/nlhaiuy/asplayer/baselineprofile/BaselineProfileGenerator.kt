package com.nlhaiuy.asplayer.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Baseline Profile 生成器：关键路径 = 冷启动到首屏 + 列表滚动 + 详情 + 播放页。
 * 生成命令：./gradlew :app:generateBaselineProfile（CI 的 baseline-profile workflow 亦可手动触发）。
 * 目标包名按 flavor 取 applicationId（stable 正式版 / beta .test），规则合并进 main 共用。
 *
 * 详情/播放路径依赖在线分区真实数据（首屏默认本地空库，无作品可点），
 * 因此全程 best-effort：任一步等不到目标（CI 无网、站点拦截、列表为空）
 * 就提前结束本轮，绝不让生成失败；实际覆盖以回填产物里是否出现
 * 详情/播放页类为准，不凭 journey 写了就宣称覆盖。
 *
 * 迭代上限低于官方默认（15/3）：在线 journey 每轮含网络等待，
 * 默认值实测 CI 生成 36 分钟（2026-12-24），封顶后仍要求连续
 * 2 轮稳定才收尾，换取重跑生成在可接受时间内完成。
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun startup() = baselineProfileRule.collect(
        packageName = PACKAGE_NAME,
        maxIterations = 8,
        stableIterations = 2,
        includeInStartupProfile = true,
    ) {
        startActivityAndWait()
        device.wait(Until.hasObject(By.pkg(PACKAGE_NAME).depth(0)), 10_000)
        device.waitForIdle()
    }

    @Test
    fun listScroll() = baselineProfileRule.collect(
        packageName = PACKAGE_NAME,
        maxIterations = 8,
        stableIterations = 2,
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

    @Test
    fun detailAndPlayer() = baselineProfileRule.collect(
        packageName = PACKAGE_NAME,
        maxIterations = 6,
        stableIterations = 2,
    ) {
        startActivityAndWait()
        Thread.sleep(1_500)
        if (!openAsmrOne(device)) return@collect
        val card = waitForCard(device) ?: return@collect
        device.click(card.visibleCenter.x, card.visibleCenter.y)
        // 详情页：等播放按钮出现（数据加载完成标志）。不用 waitForIdle：
        // 跑马灯/波浪动画让无障碍一直忙碌，固定短睡更可控
        device.wait(Until.findObject(By.text("播放")), 15_000) ?: return@collect
        Thread.sleep(2_000)
        // 滚两屏看目录行再回顶部
        repeat(2) {
            device.swipe(
                device.displayWidth / 2, device.displayHeight * 3 / 4,
                device.displayWidth / 2, device.displayHeight / 4, 12,
            )
            Thread.sleep(800)
        }
        repeat(2) {
            device.swipe(
                device.displayWidth / 2, device.displayHeight / 4,
                device.displayWidth / 2, device.displayHeight * 3 / 4, 12,
            )
            Thread.sleep(800)
        }
        // 点播放：曲目列表可能晚于详情头加载、按钮先禁用，点后等迷你栏，
        // 没出现就重试，最多 4 次（2026-12-24 首跑只点一次未进播放页）
        var mini: UiObject2? = null
        repeat(4) {
            if (mini != null) return@repeat
            val play = device.findObject(By.text("播放")) ?: return@repeat
            device.click(play.visibleCenter.x, play.visibleCenter.y)
            mini = waitForMiniPlayer(device, 6_000)
        }
        // 迷你栏点左侧区域进全屏播放页，避开右侧播放/下一首按钮；
        // 语义节点没找到时按贴底整宽栏的几何位置兜底点一次
        val bounds = mini?.visibleBounds
        if (bounds != null) {
            device.click(bounds.left + bounds.width() / 4, bounds.centerY())
        } else {
            device.click(device.displayWidth / 4, device.displayHeight * 15 / 16)
        }
        // 播放页停留数秒，覆盖封面/歌词预览/SeekBar 首帧组合
        Thread.sleep(4_000)
    }

    /**
     * 切到 ASMRONE 分区：点左上分区标题（本地音声库）开菜单再点 ASMRONE。
     * collect 多轮迭代间分区选择会被持久化，后续轮次可能已在 ASMRONE，
     * 此时标题即 ASMRONE、无需再切。两条路都走不通返回 false。
     */
    private fun openAsmrOne(device: UiDevice): Boolean {
        val localTitle = device.wait(Until.findObject(By.text("本地音声库")), 5_000)
        if (localTitle == null) {
            // 可能已在 ASMRONE（上一轮切过并持久化），直接按已切换处理
            return device.findObject(By.text("ASMRONE")) != null
        }
        device.click(localTitle.visibleCenter.x, localTitle.visibleCenter.y)
        val item = device.wait(Until.findObject(By.text("ASMRONE")), 5_000) ?: return false
        device.click(item.visibleCenter.x, item.visibleCenter.y)
        device.waitForIdle()
        return true
    }

    /**
     * 等作品卡出现：两列网格卡是宽高都大的可点节点（宽 ≥ 屏宽 35%、
     * 高 ≥ 屏高 12%、位于标题区下方），芯片/图标按钮尺寸远小于此。
     * 在线列表依赖网络，最多等 30 秒，超时返回 null（本轮只覆盖到列表壳）。
     */
    private fun waitForCard(device: UiDevice): UiObject2? {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            val card = device.findObjects(By.clickable(true))
                .filter { obj ->
                    val b = obj.visibleBounds
                    b.width() >= device.displayWidth * 35 / 100 &&
                        b.height() >= device.displayHeight * 12 / 100 &&
                        b.top >= device.displayHeight / 5
                }
                .minByOrNull { it.visibleBounds.top }
            if (card != null) return card
            Thread.sleep(2_000)
        }
        return null
    }

    /** 等迷你播放器出现：贴底的整宽可点 Surface（宽 ≥ 屏宽 60%、顶 ≥ 屏高 70%）。 */
    private fun waitForMiniPlayer(device: UiDevice, timeoutMs: Long): UiObject2? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val mini = device.findObjects(By.clickable(true)).firstOrNull { obj ->
                val b = obj.visibleBounds
                b.width() >= device.displayWidth * 60 / 100 &&
                    b.top >= device.displayHeight * 7 / 10
            }
            if (mini != null) return mini
            Thread.sleep(1_000)
        }
        return null
    }

    private companion object {
        const val PACKAGE_NAME = BuildConfig.TARGET_PACKAGE
    }
}
