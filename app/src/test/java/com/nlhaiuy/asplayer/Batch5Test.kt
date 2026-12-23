package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.AccountScope
import com.nlhaiuy.asplayer.core.HttpIdentity
import com.nlhaiuy.asplayer.core.SubtitlePriority
import com.nlhaiuy.asplayer.data.MemberOp
import com.nlhaiuy.asplayer.data.SyncPrepare
import com.nlhaiuy.asplayer.data.rollbackPlan
import com.nlhaiuy.asplayer.data.syncPrepareDecision
import com.nlhaiuy.asplayer.diagnostics.CrashLog
import com.nlhaiuy.asplayer.ui.UiStrings
import com.nlhaiuy.asplayer.ui.clipForShare
import com.nlhaiuy.asplayer.ui.formatsOf
import com.nlhaiuy.asplayer.ui.trackGroupTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第五批回归（审计 3/13/31/47/52/57/64）：清理与一致性的纯逻辑。 */
class Batch5Test {

    // ---- 13 字幕优先级：手动 > 站内 > 在线人工 > 本地包 > 在线AI ----

    @Test
    fun subtitlePriorityFullOrder() {
        val tiers = SubtitlePriority.Tier.entries
        // 逐档关掉最高档，下一档接上；全关为 null
        for (i in tiers.indices) {
            val flags = BooleanArray(tiers.size) { it >= i }
            assertEquals(
                tiers[i],
                SubtitlePriority.decide(flags[0], flags[1], flags[2], flags[3], flags[4]),
            )
        }
        assertNull(SubtitlePriority.decide(false, false, false, false, false))
        // 手动压过一切，站内压过已落盘三档
        assertEquals(
            SubtitlePriority.Tier.MANUAL,
            SubtitlePriority.decide(true, true, true, true, true),
        )
        assertEquals(
            SubtitlePriority.Tier.SITE,
            SubtitlePriority.decide(false, true, true, true, true),
        )
        assertEquals(
            listOf(
                SubtitlePriority.Tier.ONLINE_MANUAL,
                SubtitlePriority.Tier.LOCAL,
                SubtitlePriority.Tier.ONLINE_AI,
            ),
            SubtitlePriority.cachedOrder,
        )
    }

    // ---- 13 mutateMarks 回滚计划 ----

    @Test
    fun rollbackAddDeletesRelationAndCount() {
        val op = MemberOp("fav", 9, member = true, baseMember = false, createdAt = 100)
        val plan = rollbackPlan(op, relationExists = true, minPos = -1.0)
        assertTrue(plan.deleteRelation)
        assertNull(plan.restorePos)
        assertEquals(-1, plan.totalDelta)
    }

    @Test
    fun rollbackRemoveRestoresOriginalPosAndCount() {
        val op = MemberOp("fav", 9, member = false, baseMember = true, createdAt = 100, pos = 3.5)
        val plan = rollbackPlan(op, relationExists = false, minPos = -2.0)
        assertFalse(plan.deleteRelation)
        assertEquals(3.5, plan.restorePos!!, 0.0)
        assertEquals(1, plan.totalDelta)
        // 无原 pos 排最前；关系已被并发刷新放回则不重复放
        val noPos = op.copy(pos = null)
        assertEquals(-3.0, rollbackPlan(noPos, false, -2.0).restorePos!!, 0.0)
        assertNull(rollbackPlan(op, relationExists = true, minPos = -2.0).restorePos)
    }

    // ---- 13 Store 旧键认领判定 ----

    @Test
    fun legacyClaimDecision() {
        assertEquals(
            AccountScope.LegacyClaim.USE_SCOPED,
            AccountScope.legacyClaim(scopedExists = true, legacyExists = true),
        )
        assertEquals(
            AccountScope.LegacyClaim.CLAIM_LEGACY,
            AccountScope.legacyClaim(scopedExists = false, legacyExists = true),
        )
        assertEquals(
            AccountScope.LegacyClaim.USE_DEFAULT,
            AccountScope.legacyClaim(scopedExists = false, legacyExists = false),
        )
    }

    // ---- 13 FavoriteSync 准备判定（账号隔离） ----

    @Test
    fun syncPrepareNeverMixesAccounts() {
        fun decide(
            existing: Boolean = false,
            localBelongs: Boolean = false,
            ownerIsKey: Boolean = false,
            ownerNull: Boolean = false,
            legacyBelongs: Boolean = false,
            localBaseNull: Boolean = false,
        ) = syncPrepareDecision(existing, localBelongs, ownerIsKey, ownerNull, legacyBelongs, localBaseNull)

        // 界面是别的账号：有桶只用桶，不对账快照
        assertEquals(SyncPrepare.USE_EXISTING, decide(existing = true))
        // 界面属于该账号 / 未登录改动源自该账号：对账
        assertEquals(SyncPrepare.RECONCILE_EXISTING, decide(existing = true, ownerIsKey = true))
        assertEquals(
            SyncPrepare.RECONCILE_EXISTING,
            decide(existing = true, ownerNull = true, localBelongs = true),
        )
        // 无桶：归属明确的旧桶/未登录桶才迁移
        assertEquals(SyncPrepare.RECONCILE_LEGACY, decide(legacyBelongs = true, localBelongs = true))
        assertEquals(SyncPrepare.RECONCILE_LOCAL, decide(localBelongs = true))
        // 从未登录过：空桶对账；换账号的新账号：空桶开始不迁移
        assertEquals(SyncPrepare.RECONCILE_EMPTY, decide(ownerNull = true, localBaseNull = true))
        assertEquals(SyncPrepare.EMPTY_NEW, decide())
    }

    // ---- 3 日志分享裁剪 ----

    @Test
    fun clipForShareKeepsHeadAndTail() {
        assertEquals("短日志", clipForShare("短日志"))
        val long = "头".repeat(5_000) + "中".repeat(200_000) + "尾".repeat(5_000)
        val clipped = clipForShare(long)
        assertTrue(clipped.length < long.length)
        assertTrue(clipped.startsWith("头"))
        assertTrue(clipped.endsWith("尾"))
        assertTrue(clipped.contains("中间省略"))
    }

    // ---- 64 崩溃日志下载副本脱敏 ----

    @Test
    fun crashLogRedactMasksSecretsKeepsStack() {
        val text = """
            java.lang.IllegalStateException: 打开 /storage/emulated/0/Download/作品 失败
            请求 https://api.example.com/works?token=abc123 失败
            Authorization: Bearer xyzsecret
            password=hunter2
                at com.nlhaiuy.asplayer.MainActivity.onCreate(MainActivity.kt:42)
        """.trimIndent()
        val redacted = CrashLog.redact(text)
        assertFalse(redacted.contains("/storage/emulated"))
        assertFalse(redacted.contains("api.example.com"))
        assertFalse(redacted.contains("xyzsecret"))
        assertFalse(redacted.contains("hunter2"))
        assertTrue(redacted.contains("MainActivity.onCreate"))
    }

    // ---- 57 WebView 导航白名单 ----

    @Test
    fun webViewHostWhitelist() {
        assertTrue(HttpIdentity.webViewHostAllowed("japaneseasmr.com"))
        assertTrue(HttpIdentity.webViewHostAllowed("www.japaneseasmr.com"))
        assertTrue(HttpIdentity.webViewHostAllowed("challenges.cloudflare.com"))
        assertFalse(HttpIdentity.webViewHostAllowed("evil.example.com"))
        assertFalse(HttpIdentity.webViewHostAllowed("japaneseasmr.com.evil.com"))
        assertFalse(HttpIdentity.webViewHostAllowed(null))
    }

    // ---- 31 formatsOf 单一语义 + 目录标题回退 ----

    @Test
    fun formatsOfUnifiedSemantics() {
        assertEquals("MP3/WAV", formatsOf(listOf("a.mp3", "b.MP3", "c.wav", "readme")))
        assertEquals("", formatsOf(listOf("noext")))
        // 无格式时标题回退「音频」，不出现空白段
        assertEquals("音频 · 3", trackGroupTitle("", 3, formats = formatsOf(listOf("noext"))))
        assertEquals("MP3 · MP3 · 2", trackGroupTitle("MP3", 2, formats = "MP3"))
    }

    // ---- 47/52 高频词常量 ----

    @Test
    fun uiStringsClearHistoryUnified() {
        assertEquals("清空历史", UiStrings.CLEAR_HISTORY)
        assertEquals("取消", UiStrings.CANCEL)
        assertEquals("在 DLsite 打开", UiStrings.OPEN_DLSITE)
    }
}
