package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.OnlineViewModel
import com.nlhaiuy.asplayer.R
import androidx.compose.ui.res.stringResource

/**
 * 快捷卡片行里的一张卡片：[tile] 用给定的点击动作造出卡片，[onSelect] 是选中它要做的事。
 * [needsAccount] 为真时没登录就先弹登录面板，不执行 [onSelect]。
 */
@Immutable
internal class PartitionTile(
    val tile: (onClick: () -> Unit) -> Tile,
    val needsAccount: Boolean = false,
    val onSelect: () -> Unit,
)

/** 快捷卡片点下去之后：需要登录又没登录 → 弹登录；否则选中它，在下钻页（搜索等）里再弹回分区根。 */
internal enum class TileAction { Login, Select, SelectAndPopToRoot }

internal fun tileActionOf(needsAccount: Boolean, loggedIn: Boolean, drilled: Boolean): TileAction = when {
    needsAccount && !loggedIn -> TileAction.Login
    drilled -> TileAction.SelectAndPopToRoot
    else -> TileAction.Select
}

/**
 * 四个分区（本地、ASMRONE、JPASMR、ASMR18）共用的分区页骨架：
 * 折叠头（标题和来源切换、顶栏按钮、快捷卡片、页签）加下面的内容区，账号面板也在这里。
 * 分区只提供自己的东西：快捷卡片、页签条、每页内容。
 *
 * @param partitionKey 分区标识（local、asmr、站点 key）：标题、账号面板、弹回分区根都用它
 * @param collapse 折叠头状态，由调用方保有（要在内容里挂“下拉先展开”）
 * @param list 当前可滚动列表，点页签回顶部和折叠头拖拽用
 * @param searching 是不是搜索下钻页：顶栏的搜索图标变成“关闭搜索”
 * @param onSearch 点顶栏搜索图标
 * @param drilled 是不是下钻页：点快捷卡片要先弹回分区根
 * @param busy 顶栏右上角的后台任务转圈（列表加载以外的任务）
 * @param searchArea 搜索页的输入框等，放在快捷卡片上面
 * @param tabs 页签条：[SonaTabsRow] 或 [SonaTabStrip]
 */
@Composable
internal fun PartitionPage(
    partitionKey: String,
    online: OnlineViewModel,
    navigator: Navigator,
    onSettings: () -> Unit,
    collapse: CollapsingHeaderState,
    list: () -> ScrollableState?,
    searching: Boolean,
    onSearch: () -> Unit,
    tiles: List<PartitionTile>,
    modifier: Modifier = Modifier,
    drilled: Boolean = searching,
    busy: Boolean = false,
    searchField: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? = null,
    searchArea: @Composable () -> Unit = {},
    tabs: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val state by online.uiState.collectAsStateWithLifecycle()
    var account by remember { mutableStateOf(false) }
    // 搜索态滑动结果列表收起键盘（词与结果保留、搜索框保持展开）：挂在分区骨架一处，
    // 六分区共用。只认用户纵向拖动（UserInput 且有纵向位移），程序化滚动/回顶部
    // 是 SideEffect 不误收；一次手势只调一次 hide，fling 结束重置。
    val keyboard = LocalSoftwareKeyboardController.current
    val searchingNow by rememberUpdatedState(searching)
    val hideKeyboardOnScroll = remember(keyboard) {
        object : NestedScrollConnection {
            private var hidden = false
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (searchingNow && source == NestedScrollSource.UserInput &&
                    available.y != 0f && !hidden
                ) {
                    hidden = true
                    keyboard?.hide()
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                hidden = false
                return Velocity.Zero
            }
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                hidden = false
                return Velocity.Zero
            }
        }
    }
    // EMOE 分区点账号图标进 EMOE 自己的账号面板，其余分区是 ASMRONE 账号
    if (account) {
        if (partitionKey == "emoe") EmoeAccountSheet(online) { account = false }
        else AccountSheet(online, partitionKey) { account = false }
    }
    Box(modifier.fillMaxSize().nestedScroll(hideKeyboardOnScroll)) {
        CollapsingListPage(collapse, list, header = {
            Header(
                sourceLabel(partitionKey),
                sources = online,
                navigator = navigator,
                search = searchField,
                searching = searching,
                onCloseSearch = onSearch,
                actions = {
                    HeaderActions(
                        busy = busy,
                        searching = searching,
                        onSearch = onSearch,
                        onSettings = onSettings,
                        online = online,
                        navigator = navigator,
                        partitionKey = partitionKey,
                    ) { account = true }
                },
            ) {
                searchArea()
                ShortcutRow(
                    tiles.map { entry ->
                        entry.tile {
                            // 小分区同级页内切换、无转场、不产生导航历史；下钻页点卡片则弹回分区根再切换
                            when (tileActionOf(entry.needsAccount, state.account != null, drilled)) {
                                TileAction.Login -> account = true
                                TileAction.Select -> entry.onSelect()
                                TileAction.SelectAndPopToRoot -> {
                                    entry.onSelect()
                                    navigator.popToPartitionRoot(partitionKey)
                                }
                            }
                        }
                    },
                    Modifier.collapsingHeader(collapse),
                )
                tabs()
            }
        }, content = content)
    }
}

/**
 * 没有分页的页签条（如“‹ 发现”“清空历史”“当前列表名”）：与 [SonaTabsRow] 同高
 * （官方 48dp），左右 16dp 官方布局边距、芯片间距 8dp，条目用 [SonaTab]。
 */
@Composable
internal fun SonaTabStrip(content: @Composable RowScope.() -> Unit) {
    // 小集合（0–6 项）不用 LazyRow（审计 22）：Row + horizontalScroll 保持
    // 横滑与边距/间距，省懒列表的子组合与预取开销，急切组合至多 6 个芯片。
    Row(
        Modifier.height(TabTokens.rowHeight)
            .horizontalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 折叠过半才出回顶部箭头：展开时在顶部附近，不需要。 */
internal fun scrollTopArrowShown(fraction: Float): Boolean = fraction >= 0.5f

/**
 * 无页签页（列表/历史/收藏）的芯片带：快捷卡片折叠过半后，正中间显示一个扁平上箭头
 * （无文字无底），点它平滑滚回顶部并展开，与页签点当前项同一语义；
 * 展开状态不显示，动作芯片（新建列表/清空历史等）保持原位。
 */
@Composable
internal fun ScrollTopArrowStrip(
    collapse: CollapsingHeaderState,
    onArrowClick: () -> Unit,
    content: @Composable RowScope.() -> Unit = {},
) {
    // 箭头显隐布尔化：折叠动画逐帧不再重组芯片带，过半翻转才失效
    val arrowShown by remember(collapse) { computedStateOf { scrollTopArrowShown(collapse.fraction) } }
    Box(Modifier.fillMaxWidth().height(TabTokens.rowHeight)) {
        SonaTabStrip(content)
        if (arrowShown) {
            IconButton(onArrowClick, Modifier.align(Alignment.Center)) {
                Icon(
                    painterResource(R.drawable.ic_expand_less_rounded_fill1),
                    stringResource(R.string.partition_page_scroll_top_arrow_strip_1),
                    Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 页签对应的横向分页：相邻页预组合（beyondViewportPageCount = 1），只有当前页的封面参与共享元素转场。
 * 每页独立的数据和滚动状态由 [content] 自己管；纵向的下拉刷新和折叠头与横向滑动不冲突。
 */
@Composable
internal fun TabPager(state: PagerState, userScrollEnabled: Boolean = true, content: @Composable (page: Int) -> Unit) {
    // 全部页预组合：只预组合相邻页时，动画过半会现场组合再下一页的网格，
    // 单帧卡 33-75ms、色块跳变（页签诊断实测）。页签数少，全预组合换动画顺滑。
    HorizontalPager(
        state = state, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1,
        userScrollEnabled = userScrollEnabled,
    ) { page ->
        Box(Modifier.fillMaxSize()) {
            // 修饰符常驻，官方 isEnabled 按页切：当前页开、非当前页关。
            // 每页克隆持有者只换 enabled 状态（审计 16），翻转只失效读它的卡片。
            val parentLocals = LocalSharedLocals.current
            if (parentLocals == null) {
                content(page)
            } else {
                val pageLocals = remember(parentLocals) {
                    parentLocals.withEnabled(page == state.currentPage)
                }
                val enabled = page == state.currentPage
                if (pageLocals.enabledState.value != enabled) pageLocals.enabledState.value = enabled
                CompositionLocalProvider(LocalSharedLocals provides pageLocals) { content(page) }
            }
        }
    }
}
