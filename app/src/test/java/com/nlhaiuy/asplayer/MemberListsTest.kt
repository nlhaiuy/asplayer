package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.data.MemberOp
import com.nlhaiuy.asplayer.data.MemberRelationRef
import com.nlhaiuy.asplayer.data.memberCountAfterSeed
import com.nlhaiuy.asplayer.data.mergeMemberPage
import com.nlhaiuy.asplayer.data.opAfterLocalChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 成员列表本地真源的纯逻辑：成员派生合并、刷新与改标记并发（本地优先）、
 * 回滚操作行、计数种子与重启恢复判定。落盘与界面读本地查询不在单测范围。
 */
class MemberListsTest {

    private fun rel(id: Long, pos: Double) = MemberRelationRef(id, pos)

    private fun addOp(id: Long, createdAt: Long = 100, confirmedAt: Long? = null) =
        MemberOp("fav", id, member = true, baseMember = false, createdAt = createdAt, confirmedAt = confirmedAt)

    private fun removeOp(id: Long, createdAt: Long = 100, confirmedAt: Long? = null, pos: Double? = null) =
        MemberOp("fav", id, member = false, baseMember = true, createdAt = createdAt, confirmedAt = confirmedAt, pos = pos)

    // ---- 成员派生：刷新/追加把站内成员同步进本地关系 ----

    @Test fun refreshDerivesMembershipFromServerPage() {
        val merged = mergeMemberPage(
            existing = listOf(rel(1, 0.0), rel(2, 1.0), rel(3, 2.0)),
            serverIds = listOf(3, 1),
            serverTotal = 2,
            refresh = true,
            fetchedBefore = 3,
            ops = emptyList(),
            fetchStartedAt = 1_000,
        )
        assertEquals(listOf(3L, 1L), merged.relations.map { it.workId })
        assertEquals(2, merged.total)
        assertEquals(2, merged.fetched)
        assertTrue(merged.end)
    }

    @Test fun appendKeepsExistingAndContinuesServerOrder() {
        val merged = mergeMemberPage(
            existing = listOf(rel(9, -1.0), rel(1, 0.0), rel(2, 1.0)),
            serverIds = listOf(2, 3, 4),
            serverTotal = 10,
            refresh = false,
            fetchedBefore = 2,
            ops = emptyList(),
            fetchStartedAt = 1_000,
        )
        // 本地加入的 9 留在表头，已同步的 2 不重复，3、4 按站内顺序接在后面
        assertEquals(listOf(9L, 1L, 2L, 3L, 4L), merged.relations.map { it.workId })
        assertEquals(5, merged.fetched)
        assertEquals(10, merged.total)
        assertTrue(!merged.end)
    }

    // ---- 并发合并：刷新与改标记同时发生，本地变更优先 ----

    @Test fun unconfirmedAddSurvivesStaleRefresh() {
        // 刷新取数在改标记确认之前开始，站内页里还没有 9：本地加入保留在表头，总数加一
        val merged = mergeMemberPage(
            existing = listOf(rel(9, -1.0), rel(1, 0.0), rel(2, 1.0)),
            serverIds = listOf(1, 2),
            serverTotal = 2,
            refresh = true,
            fetchedBefore = 2,
            ops = listOf(addOp(9)),
            fetchStartedAt = 1_000,
        )
        assertEquals(listOf(9L, 1L, 2L), merged.relations.map { it.workId })
        assertEquals(3, merged.total)
        assertTrue(merged.deleteOps.isEmpty())
    }

    @Test fun unconfirmedRemoveNotResurrectedByStaleRefresh() {
        // 站内页里还有已被本地移除的 2：滤掉，总数减一
        val merged = mergeMemberPage(
            existing = listOf(rel(1, 0.0)),
            serverIds = listOf(1, 2),
            serverTotal = 2,
            refresh = true,
            fetchedBefore = 2,
            ops = listOf(removeOp(2, pos = 1.0)),
            fetchStartedAt = 1_000,
        )
        assertEquals(listOf(1L), merged.relations.map { it.workId })
        assertEquals(1, merged.total)
    }

    @Test fun confirmedBeforeFetchTrustsServerAndClearsOp() {
        // 取数开始前已确认：站内页已反映这次加入，顺序与总数以站内为准，操作行删除
        val op = addOp(9, createdAt = 100, confirmedAt = 500)
        val merged = mergeMemberPage(
            existing = listOf(rel(9, -1.0), rel(1, 0.0)),
            serverIds = listOf(1, 9),
            serverTotal = 2,
            refresh = true,
            fetchedBefore = 2,
            ops = listOf(op),
            fetchStartedAt = 1_000,
        )
        assertEquals(listOf(1L, 9L), merged.relations.map { it.workId })
        assertEquals(2, merged.total)
        assertEquals(listOf(op), merged.deleteOps)
    }

    @Test fun confirmedAfterFetchStartStillLocalFirst() {
        // 取数开始后才确认（取数可能读到改之前的站内数据）：仍以本地为准
        val merged = mergeMemberPage(
            existing = listOf(rel(9, -1.0), rel(1, 0.0)),
            serverIds = listOf(1),
            serverTotal = 1,
            refresh = true,
            fetchedBefore = 1,
            ops = listOf(addOp(9, createdAt = 100, confirmedAt = 2_000)),
            fetchStartedAt = 1_000,
        )
        assertEquals(listOf(9L, 1L), merged.relations.map { it.workId })
        assertEquals(2, merged.total)
        assertTrue(merged.deleteOps.isEmpty())
    }

    @Test fun addAlreadyInServerPageNotDoubleCounted() {
        // 站内已应用但确认还没落盘时取数：页里已有 9，总数不重复加，关系不重复
        val merged = mergeMemberPage(
            existing = listOf(rel(9, -1.0), rel(1, 0.0)),
            serverIds = listOf(9, 1),
            serverTotal = 2,
            refresh = true,
            fetchedBefore = 1,
            ops = listOf(addOp(9)),
            fetchStartedAt = 1_000,
        )
        assertEquals(listOf(9L, 1L), merged.relations.map { it.workId })
        assertEquals(2, merged.total)
    }

    @Test fun multipleLocalAddsKeepNewestFirst() {
        val merged = mergeMemberPage(
            existing = listOf(rel(8, -2.0), rel(9, -1.0), rel(1, 0.0)),
            serverIds = listOf(1),
            serverTotal = 1,
            refresh = true,
            fetchedBefore = 1,
            ops = listOf(addOp(9, createdAt = 100), addOp(8, createdAt = 200)),
            fetchStartedAt = 1_000,
        )
        assertEquals(listOf(8L, 9L, 1L), merged.relations.map { it.workId })
        assertEquals(3, merged.total)
    }

    // ---- 操作行：净变化、回滚依据、重启恢复 ----

    @Test fun opNetZeroDeletesOp() {
        // 加入后又移除（都未确认）：净变化为零，操作行删除，计数净增减为零
        val added = opAfterLocalChange(null, "fav", 9, member = true, now = 100, confirmed = false, pos = -1.0)
        assertEquals(1, added?.netDelta)
        assertNull(opAfterLocalChange(added, "fav", 9, member = false, now = 200, confirmed = false, pos = -1.0))
        // 移除后又加入同理
        val removed = opAfterLocalChange(null, "fav", 9, member = false, now = 100, confirmed = false, pos = 3.0)
        assertEquals(-1, removed?.netDelta)
        assertNull(opAfterLocalChange(removed, "fav", 9, member = true, now = 200, confirmed = false, pos = -1.0))
    }

    @Test fun opKeepsOriginalBaseAndRemovedPosForRollback() {
        // 移除记下原位置，回滚时原位放回；基准状态保留最早一份
        val removed = opAfterLocalChange(null, "fav", 9, member = false, now = 100, confirmed = false, pos = 3.0)
        assertEquals(3.0, removed?.pos)
        assertEquals(true, removed?.baseMember)
        assertNull(removed?.confirmedAt)
        // 已确认的操作（通知控件/新建列表）直接记确认时间
        val confirmed = opAfterLocalChange(null, "fav", 9, member = true, now = 100, confirmed = true, pos = -1.0)
        assertEquals(100L, confirmed?.confirmedAt)
        assertTrue(confirmed!!.reflectedIn(fetchStartedAt = 100))
        assertTrue(!confirmed.reflectedIn(fetchStartedAt = 99))
    }

    @Test fun restartRecoveryConfirmsPendingAtProcessStart() {
        // 启动对账在 SQL 里按 createdAt < 进程启动时刻确认（审计 9，
        // MemberDao.reconcilePending），纯逻辑侧守确认后的对账语义：
        // 按启动时刻确认的操作，之后取数（开始晚于确认）以站内为准，
        // 确认前开始的取数不算已反映、本地先行
        val recovered = addOp(9, createdAt = 100, confirmedAt = 5_000)
        assertTrue(recovered.reflectedIn(fetchStartedAt = 6_000))
        assertTrue(!recovered.reflectedIn(fetchStartedAt = 4_000))
        // 未确认操作不算已反映：本进程新操作等云端 confirm/rollback
        val fresh = addOp(10, createdAt = 5_100, confirmedAt = null)
        assertTrue(!fresh.reflectedIn(fetchStartedAt = 6_000))
    }

    @Test fun localChangeRefreshesCreatedAt() {
        // 本进程触碰旧操作刷新 createdAt：对账时间界据此放过它
        val old = addOp(9, createdAt = 100, confirmedAt = null)
        val touched = opAfterLocalChange(
            old, "fav", 9, member = true, now = 5_100, confirmed = false, pos = -1.0,
        )
        assertEquals(5_100L, touched?.createdAt)
        // createdAt 已刷新到启动时刻之后，启动对账的 SQL 时间界放过它
        assertTrue(touched!!.createdAt >= 5_000)
    }

    // ---- 计数种子：只拿到站内总数时与本地计数合并 ----

    @Test fun countSeedDoesNotOverwriteLocalPendingDelta() {
        // 本地计数已含未确认加入，站内总数还没含：不覆盖
        assertNull(memberCountAfterSeed(2, listOf(addOp(9)), fetchStartedAt = 1_000, currentTotal = 3))
        // 本地还没有计数：站内总数加未确认净增减
        assertEquals(3, memberCountAfterSeed(2, listOf(addOp(9)), fetchStartedAt = 1_000, currentTotal = null))
        assertEquals(1, memberCountAfterSeed(2, listOf(removeOp(9)), fetchStartedAt = 1_000, currentTotal = null))
        // 操作已反映在取数里：以站内总数为准
        val confirmed = addOp(9, createdAt = 100, confirmedAt = 500)
        assertEquals(3, memberCountAfterSeed(3, listOf(confirmed), fetchStartedAt = 1_000, currentTotal = 3))
        // 没有操作：站内总数为准
        assertEquals(5, memberCountAfterSeed(5, emptyList(), fetchStartedAt = 1_000, currentTotal = 4))
    }
}
