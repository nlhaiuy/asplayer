package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 作品网格此刻的加载状态，由各分区（本地/在线/站点）从自己的数据层翻译过来。
 *
 * @param refreshing 正在从头加载（首次加载、下拉刷新、重试）
 * @param appending 正在加载下一页（滚到底）
 * @param refreshError 从头加载失败的提示；非空时空状态显示“可重试”的错误
 * @param appendError 加载下一页失败的提示；非空时页脚显示“可重试”的错误
 * @param endReached 已经没有更多了；到底时页脚显示“共 N 部”
 * @param total 页脚“共 N 部”里的 N；为空时用已加载的条数
 */
@Immutable
internal class WorksGridLoad(
    val refreshing: Boolean = false,
    val appending: Boolean = false,
    val refreshError: String? = null,
    val appendError: String? = null,
    val endReached: Boolean = true,
    val total: Int? = null,
)

/** 网格页脚显示什么：同一时刻只有一种，互不重叠。 */
internal enum class GridFooter { None, Notice, Error, Loading, Total }

/**
 * 由加载状态算出页脚内容。
 * 阻塞提示（如站点要求验证）最优先；其次追加失败（要给重试）；正在追加只显示一个指示器；
 * 到底了才显示结尾文字（[showEnd] 为假的分区不显示）。
 */
internal fun gridFooterOf(appendError: Boolean, kind: ListLoad, endReached: Boolean, showEnd: Boolean, notice: Boolean = false): GridFooter = when {
    notice -> GridFooter.Notice
    appendError -> GridFooter.Error
    kind == ListLoad.Append -> GridFooter.Loading
    endReached && showEnd -> GridFooter.Total
    else -> GridFooter.None
}

/**
 * 记录滚动位置的时机：有内容、且不在从头重新加载。
 * 分页重新收集的瞬间条数可能为 0，网格会把索引钳到 0；此时记下来的位置会被冲掉，所以不记。
 */
internal fun shouldRecordScroll(count: Int, refreshing: Boolean): Boolean = count > 0 && !refreshing

/** 条数回来后要不要把网格滚回记住的位置：记过位置，条数够了，而网格被钳回了顶部。 */
internal fun shouldRestoreScroll(count: Int, savedIndex: Int, firstVisibleIndex: Int): Boolean =
    savedIndex > 0 && count > savedIndex && firstVisibleIndex == 0

/**
 * 条数骤减（分页刷新只回第一页、整表替换）时要不要挂起恢复：
 * 记过的位置已超出当前条数，且还没到底（后面还有页会陆续回来）。
 * 此时网格索引被钳到第一页末尾（跳回上面一截），不能把钳制后的位置记下来覆盖原位置，
 * 要等条数涨回超过记住的位置再滚回去。
 */
internal fun shouldPendRestore(count: Int, savedIndex: Int, endReached: Boolean): Boolean =
    savedIndex > 0 && count in 1..savedIndex && !endReached

/** 挂起的恢复现在能不能执行：条数已涨回超过记住的位置。 */
internal fun shouldRunPendingRestore(count: Int, savedIndex: Int, pending: Boolean): Boolean =
    pending && count > savedIndex

/**
 * 取第 [index] 项的 key；下标越界（数据在重新测量的瞬间被刷新清空，回调读到的已不是建内容时的那份）
 * 时返回一个按下标区分的备用 key，不抛异常。key 必须能存进 Bundle，所以用字符串。
 */
internal fun gridKeyOf(index: Int, itemKey: (Int) -> Any): Any =
    try { itemKey(index) } catch (_: IndexOutOfBoundsException) { "stale:$index" }

/** 取第 [index] 项；下标越界同上，当作未加载的占位（null）。 */
internal fun <T : Any> gridItemOf(index: Int, itemAt: (Int) -> T?): T? =
    try { itemAt(index) } catch (_: IndexOutOfBoundsException) { null }

/**
 * 三个分区共用的作品网格页：网格本身（规格见 [WorkLazyGrid]）、滚动位置保存与恢复、
 * 下拉刷新（先展开折叠头，再拉开橡皮筋）、空状态占满整页、首次加载/刷新/追加各自唯一的指示器、
 * 错误重试、页脚。各分区只提供数据、卡片怎么画和刷新做什么。
 *
 * @param state 网格滚动状态；由调用方决定怎么保存（按目的地保存见 rememberSaveable + [LazyGridState.Saver]）
 * @param count 作品条数
 * @param itemKey 第 index 项的稳定 key；下标越界时网格改用备用 key（见 [gridKeyOf]）
 * @param itemAt 第 index 项；为空表示分页的未加载占位，画同尺寸的空卡片；下标越界时也当占位
 * @param scrollKey 区分同一页位置下不同列表（排序、搜索）的 key，用来保存/恢复滚动位置
 * @param active 在 Pager 里是否是当前页：只有当前页把滚动状态报给折叠头部
 * @param onList 把滚动状态报给折叠头部（离开组合时报空）
 * @param onRefresh 下拉刷新做什么；为空表示这个列表不能下拉刷新
 * @param onRetry 错误的“重试”做什么
 * @param endLabel 到底时页脚显示的文字，参数是总数（[WorksGridLoad.total]，没有就用已加载条数）；为空则不显示
 * @param notice 阻塞提示（如站点要求先验证）：有就替换空状态内容和页脚
 * @param header 放在作品卡片之前的整行内容（只在有作品时出现，如本地的“继续收听”）
 * @param empty 没有作品时的内容（不含加载失败，失败由本组件显示可重试的错误）
 * @param card 一张作品卡片；作用域里有 animateItem
 */
@Composable
internal fun <T : Any> WorksGrid(
    state: LazyGridState,
    count: Int,
    itemKey: (Int) -> Any,
    itemAt: (Int) -> T?,
    collapse: CollapsingHeaderState,
    onRefresh: (() -> Unit)?,
    load: WorksGridLoad = WorksGridLoad(),
    scrollKey: Any? = null,
    active: Boolean = true,
    onList: (LazyGridState?) -> Unit = {},
    onRetry: () -> Unit = {},
    endLabel: ((Int) -> String)? = null,
    notice: (@Composable () -> Unit)? = null,
    header: LazyGridScope.() -> Unit = {},
    empty: @Composable ColumnScope.() -> Unit,
    card: @Composable LazyGridItemScope.(T) -> Unit,
) {
    // 记住位置：分页重新收集的瞬间 itemCount 可能为 0，此时若组合空网格，
    // LazyGridState 会把 firstVisibleItemIndex 钳到 0，数据回来就回顶部。数据足够时恢复。
    var savedIndex by rememberSaveable(scrollKey) { mutableIntStateOf(state.firstVisibleItemIndex) }
    var savedOffset by rememberSaveable(scrollKey) { mutableIntStateOf(state.firstVisibleItemScrollOffset) }
    // 条数骤减挂起恢复：详情改标记后收藏/进度/列表分页过期重取，第一页回来整表替换，
    // 条数从上百骤减到一页，索引被钳到第一页末尾（跳回上面一截）。挂起期间不记钳制后的位置，
    // 后续页陆续回来、条数涨过记住的位置再滚回去；用户手动滚动则取消挂起、按新位置记。
    var pendingRestore by rememberSaveable(scrollKey) { mutableStateOf(false) }
    // 协程里要读最新值，不能捕获启动时的条数
    val recordable by rememberUpdatedState(shouldRecordScroll(count, load.refreshing))
    val recording by rememberUpdatedState(recordable && !pendingRestore)
    LaunchedEffect(state) {
        snapshotFlow {
            Triple(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset, state.isScrollInProgress)
        }.collect { (i, o, scrolling) ->
            if (scrolling && pendingRestore) pendingRestore = false
            if (recording || (scrolling && recordable)) {
                savedIndex = i; savedOffset = o
            }
        }
    }
    LaunchedEffect(count, load.endReached) {
        if (shouldPendRestore(count, savedIndex, load.endReached)) pendingRestore = true
        if (shouldRunPendingRestore(count, savedIndex, pendingRestore)) {
            state.scrollToItem(savedIndex, savedOffset)
            pendingRestore = false
        } else if (pendingRestore && load.endReached && count <= savedIndex) {
            // 数据真的变少了（作品离开当前列表且已到底）：停在钳制处即相邻位置，不再等
            pendingRestore = false
        } else if (shouldRestoreScroll(count, savedIndex, state.firstVisibleItemIndex)) {
            state.scrollToItem(savedIndex, savedOffset)
        }
    }

    // 下拉手动触发的刷新：即使列表是空的也属于“刷新”而不是“首次加载”；
    // 网格和刷新壳不能卸载，否则指示器会随之消失
    var pulled by remember(scrollKey) { mutableStateOf(false) }
    LaunchedEffect(load.refreshing) { if (!load.refreshing) pulled = false }
    val effectiveCount = count
    val kind = listLoadOf(hasItems = effectiveCount > 0, replacing = load.refreshing, appending = load.appending, userPulled = pulled)
    // 首次加载数据还没回来时不组合空网格（避免滚动索引被钳到顶部）：整页居中一个加载指示器
    if (kind == ListLoad.Initial) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { AppLoadingIndicator() }
        return
    }

    // Pager 里相邻页也会被预先组合：只有当前页把滚动状态报给折叠头部
    LaunchedEffect(active, state) { if (active) onList(state) }
    DisposableEffect(state) { onDispose { if (active) onList(null) } }

    WorkLazyGrid(
        state = state,
        // 下拉先展开快捷行，完全展开后再下拉才拉开橡皮筋触发刷新（见 CollapsingHeaderState.expandFirstConnection）
        modifier = Modifier.expandHeaderFirst(collapse, state),
        refreshing = load.refreshing,
        onRefresh = onRefresh?.let { refresh -> { pulled = true; refresh() } },
    ) {
        if (effectiveCount == 0) {
            // 空状态是撑满视口的一项：错误可重试，其余由分区自己决定显示什么
            emptyFillItem(state) {
                val error = load.refreshError
                when {
                    notice != null -> notice()
                    error != null -> ErrorRetry(error, onRetry)
                    else -> empty()
                }
            }
            return@WorkLazyGrid
        }
        header()
        // 传进来的回调可能在数据已变之后才被调用（重新测量），所以取 key 和取内容都要容忍下标越界
        items(count, key = { gridKeyOf(it, itemKey) }, contentType = { "work" }) { index ->
            val item = gridItemOf(index, itemAt)
            if (item == null) {
                // 分页未加载占位：同尺寸空卡片，索引和行高都不动
                WorkCard(cover = null, title = "", subtitle = "", modifier = Modifier.animateItem(), onClick = {})
            } else {
                card(item)
            }
        }
        val footer = gridFooterOf(load.appendError != null, kind, load.endReached, endLabel != null, notice != null)
        if (footer != GridFooter.None || endLabel != null) {
            item(span = { GridItemSpan(maxLineSpan) }, contentType = "footer") {
                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) {
                    when (footer) {
                        GridFooter.Notice -> notice?.invoke()
                        GridFooter.Error -> ErrorRetry(load.appendError ?: "加载失败", onRetry)
                        GridFooter.Loading -> AppLoadingIndicator()
                        GridFooter.Total -> Text(
                            endLabel?.invoke(load.total ?: count).orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        GridFooter.None -> Unit
                    }
                }
            }
        }
    }
}
