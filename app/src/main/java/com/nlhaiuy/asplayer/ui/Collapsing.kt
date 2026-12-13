@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.nlhaiuy.asplayer.ui

import com.nlhaiuy.asplayer.diagnostics.UiRecorder
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupScope
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 头部随列表滚动收起，用 Material 3 现成的 [TopAppBarScrollBehavior]（exitUntilCollapsed）：
 * 上滑先收头部再滚列表，下滑先把列表滚回顶再展开头部，松手停在一半时自动吸附。
 * 滚动联动、吸附、惯性都是官方实现，这里只把头部的高度告诉它，并把它的偏移换算成收起了多少像素。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
internal class CollapsingHeaderState(
    private val behavior: TopAppBarScrollBehavior,
    private val scope: CoroutineScope,
) {
    var heightPx by mutableIntStateOf(0)
        private set
    private var job: Job? = null

    val connection: NestedScrollConnection get() = behavior.nestedScrollConnection

    /** 头部完全展开时的高度，同时作为滚动行为的收起上限。 */
    fun measured(px: Int) {
        if (px == heightPx) return
        heightPx = px
        behavior.state.heightOffsetLimit = -px.toFloat()
    }

    val offsetPx: Float get() = (-behavior.state.heightOffset).coerceIn(0f, heightPx.toFloat())
    val fraction: Float get() = if (heightPx == 0) 0f else offsetPx / heightPx

    /** 手动拖动头部时用：负数是收起，返回实际用掉的量，符号和传入一致。 */
    fun collapseBy(delta: Float): Float {
        job?.cancel()
        val bar = behavior.state
        val before = bar.heightOffset
        bar.heightOffset = before + delta
        return bar.heightOffset - before
    }

    private fun animateTo(target: Float) {
        job?.cancel()
        val from = offsetPx
        if (from == target) return
        job = scope.launch { animate(from, target) { value, _ -> behavior.state.heightOffset = -value } }
    }

    /** 松手时停在一半：吸附到更近的一端。 */
    fun settle() {
        val from = offsetPx
        if (from <= 0f || from >= heightPx) return
        animateTo(if (from < heightPx / 2f) 0f else heightPx.toFloat())
    }

    fun open() = animateTo(0f)

    /**
     * 下拉先展开头部、展开完才轮到下拉刷新：把这个 connection 挂在
     * PullToRefreshBox 里面、列表外面，nested scroll 的 onPreScroll
     * 从内向外分发，它先于 PullToRefreshBox 消费下拉量。
     * 只在列表已到顶时消费，否则下拉先滚列表回顶（exitUntilCollapsed 原有顺序）。
     * 之前 PullToRefreshBox 在内层先吃掉下拉，头部收起后就再也拉不下来。
     */
    fun expandFirstConnection(atTop: () -> Boolean): NestedScrollConnection =
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0f || offsetPx <= 0f || !atTop()) return Offset.Zero
                val consumed = collapseBy(available.y)
                return Offset(0f, consumed)
            }
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberCollapsingHeaderState(): CollapsingHeaderState {
    val scope = rememberCoroutineScope()
    val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val state = remember(scope, behavior) { CollapsingHeaderState(behavior, scope) }
    // 折叠偏移按目的地 saved state 保存：进作品页再返回恢复原折叠状态，不展开。
    // heightPx 重新测量前 offsetPx 被钳到 0，所以保存像素偏移、测高后恢复。
    var savedOffset by rememberSaveable { mutableFloatStateOf(0f) }
    LaunchedEffect(state.heightPx) {
        if (state.heightPx > 0 && savedOffset > 0f && behavior.state.heightOffset == 0f) {
            behavior.state.heightOffset = -savedOffset.coerceAtMost(state.heightPx.toFloat())
        }
    }
    DisposableEffect(state) {
        onDispose { savedOffset = state.offsetPx }
    }
    return state
}

/** 头部随 [state] 收起：高度缩小、内容在剩下的高度里被裁掉，前半程淡出。 */
internal fun Modifier.collapsingHeader(state: CollapsingHeaderState): Modifier =
    clipToBounds()
        .layout { measurable, constraints ->
            val placeable = if (state.offsetPx == 0f) {
                measurable.measure(constraints.copy(maxHeight = Constraints.Infinity)).also { state.measured(it.height) }
            } else {
                val height = (state.heightPx - state.offsetPx.roundToInt()).coerceAtLeast(0)
                measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
            }
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
        .graphicsLayer { alpha = 1f - min(state.fraction * 2f, 1f) }

/** 快捷卡片；[shape] 是图标底形（Material 3 Expressive 的 MaterialShapes），全应用统一用四个形状：Clover4Leaf/Square/Sunny/Cookie6Sided。 */
internal class Tile(
    val label: String,
    val icon: ImageVector,
    val shape: androidx.graphics.shapes.RoundedPolygon,
    val onClick: () -> Unit,
)

/** 拖动头部等于拖动它下面的列表：上拖先收头部再滚列表，下拖先把列表滚回顶再展开头部。 */
@Composable
internal fun Modifier.collapsingHeaderDrag(state: CollapsingHeaderState, list: () -> androidx.compose.foundation.gestures.ScrollableState?): Modifier {
    val drag = androidx.compose.foundation.gestures.rememberDraggableState { delta ->
        fun scrollList(amount: Float) = if (amount == 0f) 0f else -(list()?.dispatchRawDelta(-amount) ?: 0f)
        if (delta < 0f) {
            val collapsed = state.collapseBy(delta)
            scrollList(delta - collapsed)
        } else {
            val scrolled = scrollList(delta)
            state.collapseBy(delta - scrolled)
        }
    }
    // 用 draggable 而不是 scrollable：scrollable 会让里面的按下反馈延迟，卡片的按钮组效果就看不到了
    return this.draggable(
        state = drag,
        orientation = androidx.compose.foundation.gestures.Orientation.Vertical,
        onDragStopped = { state.settle() },
    )
}

/**
 * Sona 首页的一排快捷入口，按 Material 3 的标准按钮组：每张卡片 customItem + weight + animateWidth，
 * 按住的卡片变宽、相邻的让位，松手后等变宽走到 75% 再回弹（所以点一下也看得到）。
 * 每张卡片的 InteractionSource 放在行外面：卡片重组时不会换掉，按钮组才不会丢掉松手事件而卡在变宽状态。
 */
@Composable
internal fun ShortcutRow(tiles: List<Tile>, modifier: Modifier = Modifier) {
    var rowWidthPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val gapPx = with(androidx.compose.ui.platform.LocalDensity.current) { 4.dp.roundToPx() }
    val resting = (rowWidthPx - gapPx * (tiles.size - 1)) / tiles.size
    val sources = remember(tiles.size) { List(tiles.size) { MutableInteractionSource() } }
    ButtonGroup(
        overflowIndicator = {},
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .onSizeChanged { rowWidthPx = it.width },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tiles.forEachIndexed { i, tile -> tileItem(tile, i, tiles.lastIndex, resting, sources[i]) }
    }
}

private class TileShape(val index: Int, val last: Int, val press: () -> Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density,
    ): androidx.compose.ui.graphics.Outline {
        val outer = androidx.compose.ui.unit.lerp(20.dp, 8.dp, press())
        val inner = 6.dp
        val shape = when (index) {
            0 -> RoundedCornerShape(outer, inner, inner, outer)
            last -> RoundedCornerShape(inner, outer, outer, inner)
            else -> RoundedCornerShape(inner)
        }
        return shape.createOutline(size, layoutDirection, density)
    }
}

/** 内容按静止宽度排版，再随卡片宽度变化平移一半，所以图标和文字跟着卡片中心走，不拉伸、不重排。 */
private fun Modifier.shiftedWithWidth(restingWidthPx: Int) = layout { measurable, constraints ->
    if (restingWidthPx <= 0) {
        val p = measurable.measure(constraints)
        return@layout layout(p.width, p.height) { p.place(0, 0) }
    }
    val p = measurable.measure(Constraints(minWidth = restingWidthPx, maxWidth = restingWidthPx))
    val width = constraints.maxWidth
    layout(width, constraints.constrainHeight(p.height)) {
        p.placeWithLayer(0, 0) { translationX = (width - restingWidthPx) / 2f }
    }
}

private fun ButtonGroupScope.tileItem(
    tile: Tile,
    index: Int,
    last: Int,
    restingWidthPx: Int,
    source: MutableInteractionSource,
) = customItem(
    buttonGroupContent = {
        val held by source.collectIsPressedAsState()
        val press by androidx.compose.animation.core.animateFloatAsState(
            if (held) 1f else 0f,
            MaterialTheme.motionScheme.fastSpatialSpec(),
            label = "tilePress",
        )
        val shape = remember(index, last) { TileShape(index, last) { press } }
        // 图标底形全应用统一四个 MaterialShapes，各页面按语义复用
        val poly = tile.shape.toShape()
        // 纯色主题卡片（Material 3 filled card 配色），不放图片、不做模糊，四张一致
        Surface(
            onClick = tile.onClick,
            interactionSource = source,
            modifier = Modifier.weight(1f).fillMaxHeight().animateWidth(source),
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                Modifier.shiftedWithWidth(restingWidthPx).height(64.dp).padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 9.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    Modifier.size(28.dp).background(MaterialTheme.colorScheme.primaryContainer, poly),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(tile.icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Text(
                    tile.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    },
    menuContent = {},
)

/** 页签：Material 3 的 [FilterChip]，去掉描边和未选中的底色，只有选中的是整块药丸，和 Sona 的页签一致。 */
@Composable
internal fun SonaTab(label: String, selected: Boolean, modifier: Modifier = Modifier, capsule: Boolean = true, onClick: () -> Unit) {
    androidx.compose.material3.FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        modifier = modifier,
        shape = CircleShape,
        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = if (capsule) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        border = null,
    )
}

/**
 * 胶囊指示器在整行内的左偏移：以胶囊中心对齐页签中心，钳制在整行范围内。
 * v2.0.292 诊断日志：tabIndicatorLayout 的 constraints.maxWidth 是单个页签宽
 * （发现 187px、进度 205px）而非整行宽，旧代码拿它钳制 x，
 * 中心在第 3 个页签时 x 也被钳到 29，胶囊永远停在最左不动。
 * 必须按整行宽（最后一个页签的 left + width）钳制。
 */
internal fun tabIndicatorCapsuleX(centerPx: Int, widthPx: Int, rowWidthPx: Int): Int =
    (centerPx - widthPx / 2).coerceIn(0, (rowWidthPx - widthPx).coerceAtLeast(0))

/**
 * 页签行，完全按官方做法重置：[androidx.compose.material3.PrimaryTabRow] 与
 * HorizontalPager 共用同一个 [androidx.compose.foundation.pager.PagerState]，
 * 点页签 animateScrollToPage、滑页面同步选中，选中状态以 PagerState 为唯一来源。
 * 唯一例外是指示器：用官方 indicator 插槽画横向胶囊（secondaryContainer 底），
 * 位置/宽度按 currentPage + currentPageOffsetFraction 在相邻页签间插值跟手，
 * 索引经 tabIndicatorInterpolation 钳制，末页正偏移不会越界。
 * 点当前页签不切换，回调 [onReselect]（回顶部）。
 */
@Composable
internal fun SonaTabs(
    labels: List<String>,
    pagerState: androidx.compose.foundation.pager.PagerState,
    modifier: Modifier = Modifier,
    onReselect: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val selected = pagerState.currentPage.coerceIn(0, (labels.size - 1).coerceAtLeast(0))
    // 必须在组合阶段读滑动进度：TabRow 的 indicator 在子组合测量里执行，
    // 只在 tabIndicatorLayout 测量 lambda 里读 PagerState 不会触发重新布局，
    // 指示器会完全不动。组合阶段读则每帧重组页签行，指示器随之移动。
    val indicatorPage = pagerState.currentPage + pagerState.currentPageOffsetFraction
    val tracing = LocalUiTracing.current
    val lastTrace = remember { arrayOf("") }
    androidx.compose.material3.PrimaryTabRow(
        selectedTabIndex = selected,
        modifier = modifier,
        containerColor = Color.Transparent,
        divider = {},
        indicator = {
            Box(
                Modifier
                    // indicator 插槽叠在页签上层（官方为底部线条不遮字），
                    // 横向胶囊必须降到页签文字下层，否则选中页签文字被胶囊盖住
                    .zIndex(-1f)
                    .tabIndicatorLayout { measurable, constraints, tabPositions ->
                        val pageFloor = kotlin.math.floor(indicatorPage).toInt()
                        val interp = com.nlhaiuy.asplayer.core.tabIndicatorInterpolation(
                            pageFloor,
                            indicatorPage - pageFloor,
                            tabPositions.size,
                        )
                        val from = tabPositions[interp.from]
                        val to = tabPositions[interp.to]
                        fun lerp(a: androidx.compose.ui.unit.Dp, b: androidx.compose.ui.unit.Dp) =
                            a + (b - a) * interp.fraction
                        val center = lerp(from.left + from.width / 2, to.left + to.width / 2)
                        // 整行宽 = 最后一个页签的右边缘；constraints.maxWidth 只是单个页签宽，
                        // 拿它做布局宽/钳制会把胶囊永远钳在最左（v2.0.292 日志 x 恒为 29/18）
                        val rowWidthPx = tabPositions.lastOrNull()
                            ?.let { (it.left + it.width).roundToPx() }
                            ?: constraints.maxWidth
                        // 胶囊宽度 = 文字宽 + 左右各 16dp 内边距，与原页签一致；高 32dp 横向胶囊
                        val capsuleWidth = lerp(from.contentWidth, to.contentWidth) + 32.dp
                        val widthPx = capsuleWidth.roundToPx().coerceAtMost(rowWidthPx)
                        val heightPx = 32.dp.roundToPx().coerceAtMost(constraints.maxHeight)
                        val placeable = measurable.measure(
                            Constraints.fixed(widthPx, heightPx),
                        )
                        layout(rowWidthPx, constraints.maxHeight) {
                            val x = tabIndicatorCapsuleX(center.roundToPx(), widthPx, rowWidthPx)
                            placeable.place(x, (constraints.maxHeight - heightPx) / 2)
                            if (tracing) {
                                val line = "页签[${labels.first()}] x=$x 宽=$widthPx 行宽=$rowWidthPx " +
                                    "页位置=${"%.2f".format(indicatorPage)} 页签${interp.from}→${interp.to}"
                                if (line != lastTrace[0]) {
                                    lastTrace[0] = line
                                    UiRecorder.record("指示器") { line }
                                }
                            }
                        }
                    }
                    .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            )
        },
    ) {
        labels.forEachIndexed { index, label ->
            androidx.compose.material3.Tab(
                selected = index == selected,
                onClick = {
                    if (index == pagerState.currentPage && !pagerState.isScrollInProgress) onReselect()
                    else scope.launch { pagerState.animateScrollToPage(index) }
                },
                text = { Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge) },
                selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
