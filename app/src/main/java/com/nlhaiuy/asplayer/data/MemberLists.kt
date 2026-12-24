package com.nlhaiuy.asplayer.data

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.OnlinePage
import com.nlhaiuy.asplayer.core.OnlineWork
import com.nlhaiuy.asplayer.core.OnlineWorkDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * ASMRONE 成员列表（进度各档、收藏、播放列表）的本地真源。
 *
 * 数据流只有一条：界面永远读 Room 的成员关系查询（[MemberListRepository.worksFlow]），
 * 网络分页只把站内成员同步进 Room（刷新/追加合并），改标记只改本地行。
 * 没有内存叠加层：杀进程重启后成员关系、计数与未确认操作都从 Room 恢复。
 *
 * 并发合并语义（本地变更优先）：
 * - 改标记先落本地行并记一条待确认操作（[MemberOp]），云端成功后标确认时间，
 *   失败则把本地行与计数一起回滚并删操作。
 * - 一次同步只信任「取数开始时已经确认」的操作所反映的站内数据：取数开始后
 *   才确认、或还没确认的操作，合并时一律以本地为准（加入的保留在表头、
 *   移除的从站内页里滤掉、总数按操作净增减修正），同步不会覆盖本地变更。
 * - 取数开始前已确认的操作视为已反映在站内数据里，合并后删除，顺序与总数
 *   以站内为准（刷新后加入的作品回到站内顺序位置）。
 * - 进程被杀时未确认的操作在下次启动时按「已确认」处理（见
 *   [MemberListRepository.reconcilePendingOnStart]）：本地成员先原样显示，
 *   之后第一次刷新以站内为准对账，不会永久压过站内。
 */

/** 一次标记变化对某个成员列表的影响：[listKey] 为 marks|<档位>、fav 或 pl|<列表编号>。 */
data class MemberChange(val listKey: String, val member: Boolean)

/** 成员关系一行（纯逻辑形态）：作品与它在列表里的顺序位置，位置越小越靠前。 */
data class MemberRelationRef(val workId: Long, val pos: Double)

/**
 * 一条本地成员操作：[member] 是本地目标状态，[baseMember] 是操作前站内状态，
 * 两者之差是这条操作对总数的净增减。[confirmedAt] 为云端确认时间，未确认时为 null。
 * [pos] 记移除前的原位置，回滚时原位放回。
 */
data class MemberOp(
    val listKey: String,
    val workId: Long,
    val member: Boolean,
    val baseMember: Boolean,
    val createdAt: Long,
    val confirmedAt: Long? = null,
    val pos: Double? = null,
) {
    val netDelta: Int get() = (if (member) 1 else 0) - (if (baseMember) 1 else 0)

    /** 这条操作是否已反映在一次取数里：取数开始前已确认才算。 */
    fun reflectedIn(fetchStartedAt: Long): Boolean =
        confirmedAt != null && fetchStartedAt >= confirmedAt
}

/**
 * 本地改一次成员后的操作行（纯逻辑）：与已有操作合并，基准状态保留最早一份；
 * 改回基准状态（净变化为零）时操作行删除，返回 null。
 */
internal fun opAfterLocalChange(
    existing: MemberOp?,
    listKey: String,
    workId: Long,
    member: Boolean,
    now: Long,
    confirmed: Boolean,
    pos: Double?,
): MemberOp? {
    val base = existing?.baseMember ?: !member
    if (member == base) return null
    return MemberOp(
        listKey = listKey,
        workId = workId,
        member = member,
        baseMember = base,
        // 每次本地改动都刷新 createdAt：启动对账以进程启动时刻为界，
        // 本进程触碰过的操作（含改旧操作）界后时间戳保证不被误标确认
        createdAt = now,
        confirmedAt = if (confirmed) now else null,
        pos = pos ?: existing?.pos,
    )
}

/**
 * 一次本地成员变更对总数的增减（纯逻辑，审计 10）：等于操作净变化的前后差。
 * 同向重复 apply（已有同向操作）净变化不变，delta=0，不重复加减——
 * 旧实现移除时按「无关系行且未全量同步」判 -1，重复移除会多次扣 total。
 * 反向撤销（改回基准、操作删除）delta 与原操作相反，计数原样退回。
 */
internal fun memberCountDelta(existingOp: MemberOp?, newOp: MemberOp?): Int =
    (newOp?.netDelta ?: 0) - (existingOp?.netDelta ?: 0)

/**
 * 回滚计划（纯逻辑，审计 13）：云端失败时按操作方向撤销本地行。
 * 加入操作 → 删关系行；移除操作 → 按原 pos 放回（无 pos 排最前）；
 * 关系已在（并发刷新放回）不重复放。计数按 op.netDelta 反向退回。
 */
internal data class RollbackPlan(
    val deleteRelation: Boolean,
    val restorePos: Double?,
    val totalDelta: Int,
)

internal fun rollbackPlan(op: MemberOp, relationExists: Boolean, minPos: Double?): RollbackPlan =
    if (op.member) {
        RollbackPlan(deleteRelation = true, restorePos = null, totalDelta = -op.netDelta)
    } else {
        RollbackPlan(
            deleteRelation = false,
            restorePos = if (relationExists) null else op.pos ?: ((minPos ?: 0.0) - 1.0),
            totalDelta = -op.netDelta,
        )
    }

/** 一页站内成员合并进本地后的结果（纯逻辑）。 */
internal data class MemberMergeResult(
    val relations: List<MemberRelationRef>,
    val deleteOps: List<MemberOp>,
    val total: Int,
    val fetched: Int,
    val end: Boolean,
)

/**
 * 把一页站内成员合并进本地成员关系（纯逻辑，可测）：
 * - 刷新（第一页）以站内页为基准重建已同步部分；追加在已有关系后接站内顺序。
 * - 未反映在本次取数里的本地操作优先：移除的从站内页滤掉，加入的不在站内页时
 *   保留在表头（最近加入在前），总数按操作净增减修正（加入的已在站内页里
 *   说明站内已计数，不重复加）。
 * - 已反映的操作删除，站内顺序与总数为准。
 */
internal fun mergeMemberPage(
    existing: List<MemberRelationRef>,
    serverIds: List<Long>,
    serverTotal: Int,
    refresh: Boolean,
    fetchedBefore: Int,
    ops: List<MemberOp>,
    fetchStartedAt: Long,
    serverFetchedCount: Int = serverIds.size,
): MemberMergeResult {
    val pageIds = serverIds.distinct()
    val unreflected = ops.filter { !it.reflectedIn(fetchStartedAt) }
    val removedIds = unreflected.filter { !it.member }.map { it.workId }.toSet()
    val base = if (refresh) {
        pageIds.filter { it !in removedIds }
            .mapIndexed { index, id -> MemberRelationRef(id, index.toDouble()) }
    } else {
        val kept = existing.filter { it.workId !in removedIds }
        val keptIds = kept.map { it.workId }.toSet()
        kept + pageIds.withIndex()
            .filter { it.value !in removedIds && it.value !in keptIds }
            .map { MemberRelationRef(it.value, (fetchedBefore + it.index).toDouble()) }
    }
    val baseIds = base.map { it.workId }.toSet()
    val missingAdds = unreflected.filter { it.member && it.workId !in baseIds }
        .sortedByDescending { it.createdAt }
    val headBase = base.minOfOrNull { it.pos } ?: 0.0
    val head = missingAdds.mapIndexed { index, op ->
        MemberRelationRef(op.workId, headBase - (missingAdds.size - index))
    }
    val pageIdSet = pageIds.toSet()
    val delta = unreflected.sumOf { op ->
        if (op.member && op.workId in pageIdSet) 0 else op.netDelta
    }
    val fetched = (if (refresh) 0 else fetchedBefore) + serverFetchedCount
    return MemberMergeResult(
        relations = (head + base).sortedWith(compareBy({ it.pos }, { it.workId })),
        deleteOps = ops.filter { it.reflectedIn(fetchStartedAt) },
        total = (serverTotal + delta).coerceAtLeast(0),
        fetched = fetched,
        end = pageIds.isEmpty() || fetched >= serverTotal,
    )
}

/**
 * 只拿到站内总数（进度计数、播放列表一览）时与本地计数的合并（纯逻辑）：
 * 本地已有计数且有未反映的操作时不覆盖（本地计数已含这次增减），返回 null；
 * 否则以站内总数加未反映操作的净增减为准。
 */
internal fun memberCountAfterSeed(
    serverTotal: Int,
    ops: List<MemberOp>,
    fetchStartedAt: Long,
    currentTotal: Int?,
): Int? {
    val unreflected = ops.filter { !it.reflectedIn(fetchStartedAt) }
    if (currentTotal != null && unreflected.isNotEmpty()) return null
    return (serverTotal + unreflected.sumOf { it.netDelta }).coerceAtLeast(0)
}

/**
 * 成员列表的 Room 仓库：所有写操作串行（同一把锁），取数在锁外、合并在锁内，
 * 改标记与刷新并发时无论谁先落盘，合并语义都由 [mergeMemberPage] 保证本地优先。
 * [scope] 是账号数据空间（见 AccountScope），空间之间互不影响、切换不删数据。
 */
class MemberListRepository(
    private val db: OnlineDb,
    private val processStartedAt: Long = ProcessStart.atMillis,
) {

    private val mutex = Mutex()
    private val dao get() = db.memberDao()

    /** 某个成员列表的作品流：只读本地关系查询，成员增删只动那一条。 */
    fun worksFlow(scope: String, listKey: String): Flow<List<OnlineWork>> =
        dao.worksFlow(scope, listKey).map { rows ->
            rows.mapNotNull { row ->
                runCatching { AppJson.decodeFromString<OnlineWorkDto>(row.json) }
                    .getOrNull()?.toWork()
            }.distinctBy { it.id }
        }

    /** 某账号空间全部成员列表的计数流：计数由本地查询派生，不在内存里加减。 */
    fun totalsFlow(scope: String): Flow<Map<String, Int>> =
        dao.totalsFlow(scope).map { rows -> rows.mapNotNull { row -> row.total?.let { row.listKey to it } }.toMap() }

    suspend fun state(scope: String, listKey: String): MemberStateRow? = dao.state(scope, listKey)

    /**
     * 启动对账：上个进程留下的未确认操作按进程启动时刻确认。本地成员
     * 原样保留，之后第一次取数开始晚于确认时刻，合并时以站内为准，
     * 不永久压过站内。
     *
     * 只处理启动时刻之前创建的行（审计 9）：本函数在界面初始化时异步
     * 执行，执行前本进程新产生的乐观操作（createdAt 在界后，含触碰
     * 旧操作刷新过时间戳的）不被误标，云端失败回滚语义完整保留。
     * 全部账号 scope 一并对账是安全的：界前的行无论哪个账号都来自
     * 已死的进程，不存在还在飞的云端请求；只对当前账号对账反而让
     * 其他账号的残留操作永远压过站内。
     */
    suspend fun reconcilePendingOnStart() {
        mutex.withLock {
            dao.reconcilePending(at = processStartedAt, createdBefore = processStartedAt)
            // 顺带回收无关系/无操作引用的作品行（审计 39），防多账号长期累积
            dao.pruneOrphanWorks()
        }
    }

    /**
     * 把一次标记变化的成员增删落到本地行：关系、操作与计数在同一事务里改，
     * 界面读到的永远是自洽的一份。[confirmed] 为真表示云端已经改完（通知控件、
     * 新建列表），操作直接记确认；为假是乐观更新，等 [confirm] 或 [rollback]。
     */
    suspend fun applyLocal(
        scope: String,
        work: OnlineWork?,
        workId: Long,
        changes: List<MemberChange>,
        confirmed: Boolean,
        now: Long = System.currentTimeMillis(),
    ) {
        if (changes.isEmpty()) return
        mutex.withLock {
            db.useWriterConnection { it.immediateTransaction {
                if (work != null) dao.putWork(MemberWorkRow(scope, workId, encode(work)))
                changes.forEach { change -> applyChangeLocked(scope, workId, change, confirmed, now) }
            } }
        }
    }

    private suspend fun applyChangeLocked(
        scope: String,
        workId: Long,
        change: MemberChange,
        confirmed: Boolean,
        now: Long,
    ) {
        val relations = dao.relations(scope, change.listKey)
        val existingRel = relations.firstOrNull { it.workId == workId }
        val existingOp = dao.op(scope, change.listKey, workId)?.toOp()
        val state = dao.state(scope, change.listKey)
        // 已是站内成员又加入（或已全量同步确认不在列表里又移除）：本地与站内一致，
        // 不记操作、不动计数，避免把站内已计的数重复加减
        if (change.member && existingRel != null && existingOp == null) return
        if (!change.member && existingRel == null && existingOp == null && fullySynced(state)) return
        val pos = if (change.member) {
            val p = existingRel?.pos ?: ((relations.minOfOrNull { it.pos } ?: 0.0) - 1.0)
            if (existingRel == null) {
                dao.putRelation(MemberRelationRow(scope, change.listKey, workId, p))
            }
            p
        } else {
            if (existingRel != null) dao.deleteRelation(scope, change.listKey, workId)
            existingRel?.pos ?: existingOp?.pos
        }
        val op = opAfterLocalChange(existingOp, change.listKey, workId, change.member, now, confirmed, pos)
        if (op == null) dao.deleteOp(scope, change.listKey, workId)
        else dao.putOp(MemberPendingRow.of(scope, op))
        val delta = memberCountDelta(existingOp, op)
        dao.putState(
            (state ?: MemberStateRow(scope, change.listKey)).copy(
                total = state?.total?.plus(delta)?.coerceAtLeast(0),
                updatedAt = now,
            )
        )
    }

    /** 云端请求成功：把这批操作的确认时间落盘，之后的取数以站内为准。 */
    suspend fun confirm(
        scope: String,
        workId: Long,
        changes: List<MemberChange>,
        now: Long = System.currentTimeMillis(),
    ) {
        mutex.withLock {
            changes.forEach { dao.confirmOp(scope, it.listKey, workId, now) }
        }
    }

    /**
     * 云端请求失败：按原操作回滚本地行与计数（移除的原位放回），删操作。
     * 没有操作行说明这次本地没有真正改动（已是站内成员等），不回滚。
     */
    suspend fun rollback(
        scope: String,
        work: OnlineWork?,
        workId: Long,
        changes: List<MemberChange>,
        now: Long = System.currentTimeMillis(),
    ) {
        if (changes.isEmpty()) return
        mutex.withLock {
            db.useWriterConnection { it.immediateTransaction {
                if (work != null) dao.putWork(MemberWorkRow(scope, workId, encode(work)))
                changes.forEach { change ->
                    val op = dao.op(scope, change.listKey, workId)?.toOp() ?: return@forEach
                    val relations = dao.relations(scope, change.listKey)
                    val plan = rollbackPlan(
                        op,
                        relationExists = relations.any { it.workId == workId },
                        minPos = relations.minOfOrNull { it.pos },
                    )
                    if (plan.deleteRelation) dao.deleteRelation(scope, change.listKey, workId)
                    plan.restorePos?.let { pos ->
                        dao.putRelation(MemberRelationRow(scope, change.listKey, workId, pos))
                    }
                    dao.deleteOp(scope, change.listKey, workId)
                    val state = dao.state(scope, change.listKey)
                    if (state != null) {
                        dao.putState(state.copy(
                            total = state.total?.plus(plan.totalDelta)?.coerceAtLeast(0),
                            updatedAt = now,
                        ))
                    }
                }
            } }
        }
    }

    /** 把站内总数并进本地计数（进度计数、播放列表一览取到时）；语义见 [memberCountAfterSeed]。 */
    suspend fun seedCount(scope: String, listKey: String, serverTotal: Int, fetchStartedAt: Long) {
        mutex.withLock {
            db.useWriterConnection { it.immediateTransaction {
                val state = dao.state(scope, listKey)
                val ops = dao.ops(scope, listKey).map { it.toOp() }
                val total = memberCountAfterSeed(serverTotal, ops, fetchStartedAt, state?.total)
                    ?: return@immediateTransaction
                dao.putState(
                    (state ?: MemberStateRow(scope, listKey)).copy(
                        total = total,
                        updatedAt = System.currentTimeMillis(),
                    )
                )
            } }
        }
    }

    /** 新建播放列表的计数落盘：列表刚在站内建好，总数以建好时为准，成员行已由 applyLocal 落。 */
    suspend fun seedNewList(scope: String, listKey: String, total: Int) {
        mutex.withLock {
            val state = dao.state(scope, listKey)
            dao.putState(
                (state ?: MemberStateRow(scope, listKey)).copy(
                    total = total,
                    updatedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    /** 删除播放列表：本地关系、计数与操作一并删，不留残留（作品行是各列表共享的，保留）。 */
    suspend fun deleteList(scope: String, listKey: String) {
        mutex.withLock {
            db.useWriterConnection { it.immediateTransaction {
                dao.clearRelations(scope, listKey)
                dao.deleteOps(scope, listKey)
                dao.deleteState(scope, listKey)
            } }
        }
    }

    /**
     * 把取回的一页站内成员合并进本地（刷新或追加）：关系、作品行、计数与
     * 操作清理在同一事务里完成，界面只看到合并前或合并后，不看到中间态。
     * 未反映的本地操作涉及的作品行不被站内旧数据覆盖（进度字段以本地为准）。
     */
    suspend fun syncPage(
        scope: String,
        listKey: String,
        refresh: Boolean,
        fetchStartedAt: Long,
        result: OnlinePage,
    ): MemberStateRow {
        val pageWorks = result.works.distinctBy { it.id }
        return mutex.withLock {
            var mergedState: MemberStateRow? = null
            db.useWriterConnection { it.immediateTransaction {
                val state = dao.state(scope, listKey)
                val existing = dao.relations(scope, listKey)
                    .map { MemberRelationRef(it.workId, it.pos) }
                val ops = dao.ops(scope, listKey).map { it.toOp() }
                val merged = mergeMemberPage(
                    existing = existing,
                    serverIds = pageWorks.map { it.id },
                    serverTotal = result.total,
                    refresh = refresh,
                    fetchedBefore = if (refresh) 0 else state?.fetched ?: 0,
                    ops = ops,
                    fetchStartedAt = fetchStartedAt,
                    serverFetchedCount = result.works.size,
                )
                val localFirstIds = ops.filter { !it.reflectedIn(fetchStartedAt) }
                    .map { it.workId }.toSet()
                pageWorks.filter { it.id !in localFirstIds }.forEach { work ->
                    dao.putWork(MemberWorkRow(scope, work.id, encode(work)))
                }
                dao.clearRelations(scope, listKey)
                dao.putRelations(merged.relations.map {
                    MemberRelationRow(scope, listKey, it.workId, it.pos)
                })
                merged.deleteOps.forEach { dao.deleteOp(scope, it.listKey, it.workId) }
                mergedState = MemberStateRow(
                    scope = scope,
                    listKey = listKey,
                    total = merged.total,
                    nextPage = (if (refresh) 1 else state?.nextPage ?: 1) + 1,
                    fetched = merged.fetched,
                    end = merged.end,
                    synced = true,
                    updatedAt = System.currentTimeMillis(),
                )
                dao.putState(mergedState!!)
            } }
            mergedState!!
        }
    }

    private fun fullySynced(state: MemberStateRow?): Boolean =
        state != null && state.synced && state.end &&
            state.fetched >= (state.total ?: Int.MAX_VALUE)

    private fun encode(work: OnlineWork): String =
        AppJson.encodeToString(OnlineWorkDto.fromWork(work))
}
