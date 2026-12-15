@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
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
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import java.util.Locale

/**
 * 折叠头拖动量分配（纯函数，可测）：[delta] 正为下拉展开、负为上推收起，
 * 返回实际用掉的量（符号与传入一致），偏移钳在 [0, heightPx]。
 */
internal fun collapsingHeaderConsumed(delta: Float, offsetPx: Float, heightPx: Int): Float {
    if (heightPx <= 0) return 0f
    val newOffset = (offsetPx - delta).coerceIn(0f, heightPx.toFloat())
    return offsetPx - newOffset
}

/** 折叠头布局高度（纯函数，可测）：全高减收起偏移，钳在 [0, 全高]，随偏移单调变化。 */
internal fun collapsingHeaderLayoutHeight(fullHeightPx: Int, offsetPx: Float): Int =
    (fullHeightPx - offsetPx.roundToInt()).coerceIn(0, fullHeightPx.coerceAtLeast(0))

/**
 * 头部随列表滚动收起，顺序照 Material 3 exitUntilCollapsed：
 * 上滑先收头部再滚列表，下滑先把列表滚回顶再展开头部，松手停在一半时吸附。
 * 不用现成 TopAppBarScrollBehavior：它的 onPostFling snap 动画在自己的协程里
 * 绝对写 heightOffset，空状态兜底拖拽 claim 手势时列表/拖拽被取消触发 postFling，
 * snap 与手指拖动双写同一偏移且 collapseBy 取消不了它，页签行与空状态提示逐帧跳闪
 * （录屏量测：头部高度在手指位置与 +34px 间交替）。这里偏移只有一个写入口：
 * 所有拖动/滚动经 [collapseBy]（先取消吸附动画），吸附动画也只有一份 job。
 */
@Stable
internal class CollapsingHeaderState(
    private val scope: CoroutineScope,
) {
    var heightPx by mutableIntStateOf(0)
        private set
    private var job: Job? = null

    /** 收起偏移（像素，0=完全展开，heightPx=完全收起），唯一写入口是本类。 */
    private var offsetState by mutableFloatStateOf(0f)

    val offsetPx: Float get() = offsetState.coerceIn(0f, heightPx.toFloat())
    val fraction: Float get() = if (heightPx == 0) 0f else offsetPx / heightPx

    /** 头部完全展开时的高度，同时作为收起上限。 */
    fun measured(px: Int) {
        if (px == heightPx) return
        heightPx = px
        offsetState = offsetState.coerceIn(0f, px.toFloat())
    }

    // 空状态下拉闪烁诊断（tag pull）：布局采样，偏移变化 ≥8px 记一行，
    // 判读头偏移/布局高度是否逐帧振荡（非状态字段，不触发重组）
    private var diagLastOffset = Float.NaN

    fun diagLayout(layoutHeightPx: Int) {
        if (!DebugLog.enabled) return
        val offset = offsetPx
        if (!diagLastOffset.isNaN() && kotlin.math.abs(offset - diagLastOffset) < 8f) return
        diagLastOffset = offset
        DebugLog.log("pull") {
            String.format(
                Locale.US, "折叠头布局 offset=%.0f height=%d layoutHeight=%d fraction=%.2f",
                offset, heightPx, layoutHeightPx, fraction,
            )
        }
    }

    /** 恢复保存的折叠偏移（测高后调用）。 */
    fun restoreOffset(px: Float) {
        offsetState = px.coerceIn(0f, heightPx.toFloat())
    }

    /** 手动拖动头部时用：负数是收起，返回实际用掉的量，符号和传入一致。 */
    fun collapseBy(delta: Float): Float {
        job?.cancel()
        val consumed = collapsingHeaderConsumed(delta, offsetPx, heightPx)
        offsetState = offsetPx - consumed
        return consumed
    }

    private fun animateTo(target: Float) {
        job?.cancel()
        val from = offsetPx
        if (from == target) return
        DebugLog.log("pull") {
            String.format(Locale.US, "折叠头吸附开始 from=%.0f target=%.0f height=%d", from, target, heightPx)
        }
        job = scope.launch { animate(from, target) { value, _ -> offsetState = value } }
    }

    /** 松手时停在一半：吸附到更近的一端。 */
    fun settle() {
        val from = offsetPx
        if (from <= 0f || from >= heightPx) return
        animateTo(if (from < heightPx / 2f) 0f else heightPx.toFloat())
    }

    fun open() = animateTo(0f)

    /**
     * 列表滚动联动（exitUntilCollapsed 顺序）：上滑在列表滚动前先收头部；
     * 下滑不抢（列表先滚回顶、[expandFirstConnection] 在顶时先展开），
     * 列表吃不下的下拉余量在 postScroll 展开头部。甩动结束停在一半时吸附，
     * 吸附走本类 job，下一次拖动经 [collapseBy] 立即取消，不与手指双写。
     */
    val connection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (available.y >= 0f) return Offset.Zero
            return Offset(0f, collapseBy(available.y))
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (available.y <= 0f) return Offset.Zero
            return Offset(0f, collapseBy(available.y))
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            DebugLog.log("pull") {
                String.format(
                    Locale.US, "折叠头 postFling consumedY=%.0f availableY=%.0f offset=%.0f/%d",
                    consumed.y, available.y, offsetPx, heightPx,
                )
            }
            settle()
            return Velocity(0f, available.y)
        }
    }

    /**
     * 下拉先展开头部、展开完才轮到下拉刷新：把这个 connection 挂在
     * 列表外面，nested scroll 的 onPreScroll 从内向外分发，
     * 它先于列表消费下拉量，余量才拉开橡皮筋 overscroll 触发刷新。
     * 只在列表已到顶时消费，否则下拉先滚列表回顶（exitUntilCollapsed 原有顺序）。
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

@Composable
internal fun rememberCollapsingHeaderState(): CollapsingHeaderState {
    val scope = rememberCoroutineScope()
    val state = remember(scope) { CollapsingHeaderState(scope) }
    // 折叠偏移按目的地 saved state 保存：进作品页再返回恢复原折叠状态，不展开。
    // heightPx 重新测量前 offsetPx 被钳到 0，所以保存像素偏移、测高后恢复。
    var savedOffset by rememberSaveable { mutableFloatStateOf(0f) }
    LaunchedEffect(state.heightPx) {
        if (state.heightPx > 0 && savedOffset > 0f && state.offsetPx == 0f) {
            state.restoreOffset(savedOffset)
        }
    }
    DisposableEffect(state) {
        onDispose { savedOffset = state.offsetPx }
    }
    return state
}

/**
 * 头部随 [state] 收起：布局高度缩小、内容被裁掉，前半程淡出。
 * 内容永远按全高恒定约束测量，只变布局高度：此前偏移非零时用逐帧变化的
 * 固定高度约束重测内容（快捷行 ButtonGroup/卡片每帧重排），偏移过零还切换
 * 约束分支，单写修复后空状态下拉页签/重试仍闪。恒定约束下内容排版不变，
 * 下方页签与列表只随布局高度单调移动，不再有重测反馈。
 */
internal fun Modifier.collapsingHeader(state: CollapsingHeaderState): Modifier =
    clipToBounds()
        .layout { measurable, constraints ->
            val placeable = measurable.measure(
                constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity),
            )
            state.measured(placeable.height)
            val height = collapsingHeaderLayoutHeight(placeable.height, state.offsetPx)
            state.diagLayout(height)
            layout(placeable.width, height) { placeable.place(0, 0) }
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
    // 空状态下拉诊断（tag pull）：记录外层折叠拖拽是否 claim 了手势、量去哪了
    val diag = remember { floatArrayOf(0f, Float.NaN) } // [累计, 上次采样]，非状态不触发重组
    val drag = androidx.compose.foundation.gestures.rememberDraggableState { delta ->
        fun scrollList(amount: Float) = if (amount == 0f) 0f else -(list()?.dispatchRawDelta(-amount) ?: 0f)
        var scrolled = 0f
        var collapsed = 0f
        if (delta < 0f) {
            collapsed = state.collapseBy(delta)
            scrolled = scrollList(delta - collapsed)
        } else {
            scrolled = scrollList(delta)
            collapsed = state.collapseBy(delta - scrolled)
        }
        diag[0] += delta
        if (pullDiagSampled(diag[0], diag[1])) {
            diag[1] = diag[0]
            DebugLog.log("pull") {
                String.format(
                    Locale.US,
                    "折叠头拖拽 delta=%.0f 累计=%.0f 列表滚动=%.0f 头消费=%.0f 头偏移=%.0f/%.0f",
                    delta, diag[0], scrolled, collapsed, state.offsetPx, state.heightPx.toFloat(),
                )
            }
        }
    }
    // 用 draggable 而不是 scrollable：scrollable 会让里面的按下反馈延迟，卡片的按钮组效果就看不到了
    return this.draggable(
        state = drag,
        orientation = androidx.compose.foundation.gestures.Orientation.Vertical,
        onDragStopped = {
            if (diag[0] != 0f) {
                DebugLog.log("pull") {
                    String.format(Locale.US, "折叠头拖拽结束 累计=%.0f 头偏移=%.0f", diag[0], state.offsetPx)
                }
            }
            diag[0] = 0f
            diag[1] = Float.NaN
            state.settle()
        },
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

/**
 * 页签外观令牌单一来源：[SonaTabs]（PrimaryTabRow+Pager+横向胶囊）、
 * [SonaTab]（FilterChip 单动作）、ConnectedTabs（分段单选）共用同一套
 * 高度、内边距、圆角、选中/未选中色与字号令牌；语义不同不强行合成一个组件。
 */
internal object TabTokens {
    /** 胶囊/芯片/分段按钮统一高度。 */
    val height = 32.dp
    /** 文字左右内边距（胶囊宽 = 文字宽 + 两倍此值，贴合文字）。 */
    val horizontalPadding = 16.dp
    /** 页签行统一高度。 */
    val rowHeight = 52.dp
    val shape = CircleShape

    val selectedContainer: Color
        @Composable get() = MaterialTheme.colorScheme.secondaryContainer
    val selectedContent: Color
        @Composable get() = MaterialTheme.colorScheme.onSecondaryContainer
    val unselectedContainer: Color get() = Color.Transparent
    val unselectedContent: Color
        @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val labelStyle: androidx.compose.ui.text.TextStyle
        @Composable get() = MaterialTheme.typography.labelLarge
}

/** 页签：Material 3 的 [FilterChip]，去掉描边和未选中的底色，只有选中的是整块药丸，和 Sona 的页签一致。 */
@Composable
internal fun SonaTab(label: String, selected: Boolean, modifier: Modifier = Modifier, capsule: Boolean = true, onClick: () -> Unit) {
    // 去掉 48dp 最小触控高度，视觉高度与胶囊页签一致（TabTokens.height）
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalMinimumInteractiveComponentSize provides androidx.compose.ui.unit.Dp.Unspecified,
    ) {
        androidx.compose.material3.FilterChip(
            selected = selected,
            onClick = onClick,
            label = { Text(label, maxLines = 1, style = TabTokens.labelStyle) },
            modifier = modifier.height(TabTokens.height),
            shape = TabTokens.shape,
            colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                containerColor = TabTokens.unselectedContainer,
                labelColor = TabTokens.unselectedContent,
                selectedContainerColor = if (capsule) TabTokens.selectedContainer else Color.Transparent,
                selectedLabelColor = TabTokens.selectedContent,
            ),
            border = null,
        )
    }
}

/**
 * 胶囊几何（纯函数，可测）：按实测的每个页签文字中心/宽度插值。
 * 不用 TabRow indicator 插槽的坐标：各界面页签数、行宽、内边距不同，
 * tabIndicatorLayout 的 constraints/放置原点随界面变化，胶囊曾错位、
 * 被左边缘截断、停在最左。统一改为实测文字边界后，所有界面同一套算法。
 * 返回 (中心px, 宽px)；宽 = 文字宽 + 左右各 16dp（调用方换算 px 传入）。
 */
internal fun tabCapsuleGeometry(
    centersPx: List<Float>,
    widthsPx: List<Float>,
    page: Float,
): Pair<Float, Float>? {
    if (centersPx.isEmpty() || centersPx.size != widthsPx.size) return null
    val floor = kotlin.math.floor(page).toInt()
    val interp = com.nlhaiuy.asplayer.core.tabIndicatorInterpolation(floor, page - floor, centersPx.size)
    fun lerp(a: Float, b: Float) = a + (b - a) * interp.fraction
    return lerp(centersPx[interp.from], centersPx[interp.to]) to
        lerp(widthsPx[interp.from], widthsPx[interp.to])
}

/** 胶囊左偏移：中心对齐，钳制在整行内不被边缘截断。 */
internal fun tabIndicatorCapsuleX(centerPx: Int, widthPx: Int, rowWidthPx: Int): Int =
    (centerPx - widthPx / 2).coerceIn(0, (rowWidthPx - widthPx).coerceAtLeast(0))

/**
 * 页签行，完全按官方做法：[androidx.compose.material3.PrimaryTabRow] 与
 * HorizontalPager 共用同一个 [androidx.compose.foundation.pager.PagerState]，
 * 点页签 animateScrollToPage、滑页面同步选中，选中状态以 PagerState 为唯一来源。
 * 唯一例外是指示器用横向胶囊：胶囊不走 indicator 插槽坐标，而是按实测的
 * 页签文字边界统一插值定位（见 [tabCapsuleGeometry]），每个界面同一套算法，
 * 不受页签数/行宽/内边距差异影响。点当前页签回调 [onReselect]（回顶部）。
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
    // 组合阶段读滑动进度，胶囊随每帧重组跟手移动
    val indicatorPage = pagerState.currentPage + pagerState.currentPageOffsetFraction
    val density = androidx.compose.ui.platform.LocalDensity.current
    val padPx = with(density) { (TabTokens.horizontalPadding * 2).toPx() }
    // 实测边界：行原点 + 每个页签文字的中心/宽（相对行左边缘，px）
    var rowOriginX by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var rowWidthPx by remember { mutableIntStateOf(0) }
    var bounds by remember(labels.size) {
        androidx.compose.runtime.mutableStateOf<List<Pair<Float, Float>?>>(List(labels.size) { null })
    }
    val geometry = if (bounds.all { it != null }) {
        tabCapsuleGeometry(
            bounds.map { it!!.first },
            bounds.map { it!!.second + padPx },
            indicatorPage,
        )
    } else null
    Box(
        modifier.onGloballyPositioned {
            rowOriginX = it.positionInRoot().x
            rowWidthPx = it.size.width
        },
    ) {
        if (geometry != null && rowWidthPx > 0) {
            val widthPx = geometry.second.toInt().coerceAtMost(rowWidthPx)
            val xPx = tabIndicatorCapsuleX(geometry.first.toInt(), widthPx, rowWidthPx)
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .offset { androidx.compose.ui.unit.IntOffset(xPx, 0) }
                    .size(with(density) { widthPx.toDp() }, TabTokens.height)
                    .background(TabTokens.selectedContainer, TabTokens.shape),
            )
        }
        androidx.compose.material3.PrimaryTabRow(
            selectedTabIndex = selected,
            containerColor = Color.Transparent,
            divider = {},
            indicator = {},
        ) {
            labels.forEachIndexed { index, label ->
                // 不用 Tab 本体：它的 indication 状态层按整格页签 bounds 画矩形，
                // 选中时胶囊外套一圈方形底。改官方 selectable + indication 接口：
                // 点击区就是与胶囊同尺寸（文字宽+32dp、高 32dp）的横向胶囊，
                // 涟漪 clip 成 CircleShape，范围与胶囊指示器一致，无方形底。
                Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .height(TabTokens.height)
                            .clip(TabTokens.shape)
                            .selectable(
                                selected = index == selected,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = androidx.compose.material3.ripple(),
                                role = Role.Tab,
                            ) {
                                if (index == pagerState.currentPage && !pagerState.isScrollInProgress) onReselect()
                                else scope.launch { pagerState.animateScrollToPage(index) }
                            }
                            .padding(horizontal = TabTokens.horizontalPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            maxLines = 1,
                            style = TabTokens.labelStyle,
                            color = if (index == selected) TabTokens.selectedContent
                                else TabTokens.unselectedContent,
                            modifier = Modifier.onGloballyPositioned { coords ->
                                val center = coords.positionInRoot().x - rowOriginX + coords.size.width / 2f
                                val entry = center to coords.size.width.toFloat()
                                if (index < bounds.size && bounds[index] != entry) {
                                    bounds = bounds.toMutableList().also { it[index] = entry }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 快捷卡片图标底形单一来源：全应用四个形状按语义复用，各界面不再各写映射。 */
internal object ShortcutShapes {
    val discover = androidx.compose.material3.MaterialShapes.Clover4Leaf
    val progress = androidx.compose.material3.MaterialShapes.Square
    val list = androidx.compose.material3.MaterialShapes.Sunny
    val history = androidx.compose.material3.MaterialShapes.Cookie6Sided
}

/** 快捷卡片的文字/图标/底形单一来源：各分区只传点击行为，语义相同的卡片不再各写一份。 */
internal fun discoverTile(label: String, onClick: () -> Unit) = Tile(label, Icons.Outlined.Explore, ShortcutShapes.discover, onClick)
internal fun progressTile(onClick: () -> Unit) = Tile("进度", Icons.Outlined.Checklist, ShortcutShapes.progress, onClick)
internal fun favoritesTile(onClick: () -> Unit) = Tile("收藏", Icons.Outlined.FavoriteBorder, ShortcutShapes.progress, onClick)
internal fun listTile(onClick: () -> Unit) = Tile("列表", Icons.AutoMirrored.Outlined.QueueMusic, ShortcutShapes.list, onClick)
internal fun historyTile(onClick: () -> Unit) = Tile("历史", Icons.Outlined.History, ShortcutShapes.history, onClick)

/**
 * 折叠列表页脚手架（音声库/在线/站点共用一套）：纵向 nestedScroll 收起快捷卡片，
 * 内容区常驻折叠拖拽——空状态、列表不够长时上滑也能收起、下拉也能展开，
 * 不因某个界面没组合可滚动内容而失效。状态（折叠、当前列表）由调用方提升传入。
 */
@Composable
internal fun CollapsingListPage(
    collapse: CollapsingHeaderState,
    list: () -> androidx.compose.foundation.gestures.ScrollableState?,
    header: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    // 空状态下拉闪烁诊断（tag pull）：内容区 y/高度采样，判读页签/重试位置是否振荡
    val diag = remember { floatArrayOf(Float.NaN) }
    Column(
        Modifier.fillMaxSize()
            .nestedScroll(collapse.connection),
    ) {
        Box(Modifier.fadesForDetail()) { header() }
        Box(
            Modifier.weight(1f).fillMaxWidth().collapsingHeaderDrag(collapse, list)
                .onPlaced { coords ->
                    if (!DebugLog.enabled) return@onPlaced
                    val y = coords.positionInRoot().y
                    if (!diag[0].isNaN() && kotlin.math.abs(y - diag[0]) < 8f) return@onPlaced
                    diag[0] = y
                    DebugLog.log("pull") {
                        String.format(
                            Locale.US, "内容区布局 y=%.0f height=%d 头偏移=%.0f/%d",
                            y, coords.size.height, collapse.offsetPx, collapse.heightPx,
                        )
                    }
                },
        ) { content() }
    }
}

/** 页签行统一规格：高 [TabTokens.rowHeight]、页签左 12dp 右 8dp，右侧可放固定操作（排序/筛选等）。 */
@Composable
internal fun SonaTabsRow(
    labels: List<String>,
    pagerState: androidx.compose.foundation.pager.PagerState,
    onReselect: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    Row(Modifier.height(TabTokens.rowHeight), verticalAlignment = Alignment.CenterVertically) {
        SonaTabs(labels, pagerState, Modifier.weight(1f).padding(start = 12.dp, end = 8.dp), onReselect)
        trailing()
    }
}

/** 外部选中变化时 Pager 应滑到的页（纯函数，可测）：禁用/越界/已在该页/手势中都不动。 */
internal fun pagerSyncTarget(selected: Int, current: Int, pageCount: Int, scrolling: Boolean, enabled: Boolean): Int? =
    if (enabled && !scrolling && selected in 0 until pageCount && selected != current) selected else null

/**
 * 页签 Pager 与外部选中状态双向同步（各处页签共用）：滑到哪页回调哪页，
 * 外部改选中时滑过去且不打断手势。每页数据独立（真分页），不等停稳。
 */
@Composable
internal fun rememberSyncedPagerState(
    initialPage: Int,
    pageCount: Int,
    selectedIndex: Int,
    enabled: Boolean = true,
    onPageSelected: (Int) -> Unit,
): androidx.compose.foundation.pager.PagerState {
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        initialPage = initialPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0)),
        pageCount = { pageCount },
    )
    val page = pagerState.currentPage
    // 只在页真的变化时回调：启用切换/外部改选中不算滑动，避免旧页覆盖外部状态
    var previousPage by remember { mutableIntStateOf(page) }
    LaunchedEffect(page, enabled, selectedIndex) {
        if (enabled && page != previousPage && page != selectedIndex) onPageSelected(page)
        previousPage = page
    }
    LaunchedEffect(selectedIndex, enabled) {
        pagerSyncTarget(selectedIndex, pagerState.currentPage, pageCount, pagerState.isScrollInProgress, enabled)
            ?.let { pagerState.animateScrollToPage(it) }
    }
    return pagerState
}

/** 点当前页签回顶部（共用）：展开快捷卡片 + 当前列表滚回顶。 */
@Composable
internal fun rememberScrollTop(
    collapse: CollapsingHeaderState,
    list: () -> androidx.compose.foundation.gestures.ScrollableState?,
): () -> Unit {
    val scope = rememberCoroutineScope()
    return {
        collapse.open()
        scope.launch {
            when (val state = list()) {
                is androidx.compose.foundation.lazy.grid.LazyGridState -> state.animateScrollToItem(0)
                is androidx.compose.foundation.lazy.LazyListState -> state.animateScrollToItem(0)
                else -> Unit
            }
        }
    }
}
