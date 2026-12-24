@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.res.painterResource
import com.nlhaiuy.asplayer.R
import androidx.compose.animation.core.animate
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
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
import androidx.compose.ui.res.stringResource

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberCollapsingHeaderState(): CollapsingHeaderState {
    val scope = rememberCoroutineScope()
    val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val state = remember(scope, behavior) { CollapsingHeaderState(behavior, scope) }
    // 折叠偏移按目的地 saved state 保存：进作品页再返回恢复原折叠状态，不展开。
    // heightPx 重新测量前 offsetPx 被钳到 0，所以保存像素偏移、测高后恢复。
    var savedOffset by rememberSaveable { mutableFloatStateOf(0f) }
    // 同步恢复折叠偏移：SideEffect 在组合应用后、布局前执行，首帧即恢复位，
    // 不等协程调度（审计 11）
    SideEffect(state.heightPx) {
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
    val label: com.nlhaiuy.asplayer.core.UiText,
    val icon: Int,
    val shape: androidx.graphics.shapes.RoundedPolygon,
    val colors: TileColors,
    val onClick: () -> Unit,
)

/** 快捷卡片粉彩配色（浅/深两套）：底为粉彩色块、图标同色系深色（深色模式反之）。 */
internal class TileColors(
    val lightContainer: Color,
    val lightIcon: Color,
    val darkContainer: Color,
    val darkIcon: Color,
)

/**
 * Sona 首页的一排快捷入口，按 Material 3 的标准按钮组：每张卡片 customItem + weight + animateWidth，
 * 按住的卡片变宽、相邻的让位，松手后等变宽走到 75% 再回弹（所以点一下也看得到）。
 * 每张卡片的 InteractionSource 放在行外面：卡片重组时不会换掉，按钮组才不会丢掉松手事件而卡在变宽状态。
 */
@Composable
internal fun ShortcutRow(tiles: List<Tile>, modifier: Modifier = Modifier) {
    val gapPx = with(androidx.compose.ui.platform.LocalDensity.current) { 4.dp.roundToPx() }
    // 静止宽只在布局阶段用（shiftedWithWidth）：行宽由 layout 约束在测子项前算出
    // 写进普通持有者，子项布局时读 provider。旧 onSizeChanged 写状态再组合期读是
    // 反向写，首帧 resting 为负/0 还要多重组一轮才对（审计 8）
    val restingPx = remember { intArrayOf(0) }
    val tileCount = tiles.size
    val sources = remember(tiles.size) { List(tiles.size) { MutableInteractionSource() } }
    ButtonGroup(
        overflowIndicator = {},
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .layout { measurable, constraints ->
                restingPx[0] = if (constraints.hasBoundedWidth && tileCount > 0) {
                    (constraints.maxWidth - gapPx * (tileCount - 1)) / tileCount
                } else 0
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tiles.forEachIndexed { i, tile -> tileItem(tile, i, tiles.lastIndex, { restingPx[0] }, sources[i]) }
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
private fun Modifier.shiftedWithWidth(restingWidthPx: () -> Int) = layout { measurable, constraints ->
    val resting = restingWidthPx()
    if (resting <= 0) {
        val p = measurable.measure(constraints)
        return@layout layout(p.width, p.height) { p.place(0, 0) }
    }
    val p = measurable.measure(Constraints(minWidth = resting, maxWidth = resting))
    val width = constraints.maxWidth
    layout(width, constraints.constrainHeight(p.height)) {
        p.placeWithLayer(0, 0) { translationX = (width - resting) / 2f }
    }
}

private fun ButtonGroupScope.tileItem(
    tile: Tile,
    index: Int,
    last: Int,
    restingWidthPx: () -> Int,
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
        // 卡面保持 surfaceContainerLow；图标底按语义粉彩固定色（身份标识，不跟封面取色），
        // 深浅按当前主题实际明暗选套，封面取色/深色模式切换都跟得上
        val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
        val iconContainer = if (dark) tile.colors.darkContainer else tile.colors.lightContainer
        val iconTint = if (dark) tile.colors.darkIcon else tile.colors.lightIcon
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
                    Modifier.size(28.dp).background(iconContainer, poly),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(tile.icon), null, Modifier.size(16.dp), tint = iconTint)
                }
                Text(
                    tile.label.text(),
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

    // 选中底色全应用统一 primaryContainer（审计 49，与菜单/字幕选中一致）；
    // 胶囊形态与按压缩放是选定规格，只换颜色 token
    val selectedContainer: Color
        @Composable get() = MaterialTheme.colorScheme.primaryContainer
    val selectedContent: Color
        @Composable get() = MaterialTheme.colorScheme.onPrimaryContainer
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
            // Expressive 形变（未选 medium、选中 full、按下 small）；颜色保留 TabTokens
            // （未选透明、选中 primaryContainer 全应用统一），不换 tonal 页签底色
            shapes = androidx.compose.material3.FilterChipDefaults.shapes(),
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
    val density = androidx.compose.ui.platform.LocalDensity.current
    val padPx = with(density) { (TabTokens.horizontalPadding * 2).toPx() }
    val capsuleHeightPx = with(density) { TabTokens.height.roundToPx() }
    // 实测边界存普通持有者（行原点/行宽 + 每页签文字中心/宽，相对行左边缘 px）：
    // onPlaced 在 layout 阶段写入不触发重组；boundsVersion 只在边界真变化时自增，
    // 胶囊在 layout 阶段读它和 pager 滑动进度算几何——跟手滑动只重排胶囊，不重组页签行。
    val measured = remember(labels.size) {
        object {
            var rowOriginX = 0f
            var rowWidthPx = 0
            val bounds = arrayOfNulls<Pair<Float, Float>>(labels.size)
        }
    }
    val boundsVersion = remember { mutableIntStateOf(0) }
    Box(
        modifier.onPlaced {
            val origin = it.positionInRoot().x
            if (measured.rowOriginX != origin || measured.rowWidthPx != it.size.width) {
                measured.rowOriginX = origin
                measured.rowWidthPx = it.size.width
                boundsVersion.intValue++
            }
        },
    ) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .layout { measurable, constraints ->
                    // layout 阶段读：边界版本 + pager 当前页/偏移，滑动每帧只重排这一层
                    boundsVersion.intValue
                    val rowWidthPx = measured.rowWidthPx
                    val bounds = measured.bounds
                    // 几何直接读实测数组插值（与 tabCapsuleGeometry 同算法）：
                    // 滑动逐帧 layout 不再 map 出两份 List 与 Pair（审计 24）
                    var centerPx = 0f
                    var capsuleWidthPx = 0f
                    var measuredAll = rowWidthPx > 0 && bounds.isNotEmpty()
                    if (measuredAll) {
                        for (entry in bounds) if (entry == null) { measuredAll = false; break }
                    }
                    if (measuredAll) {
                        val page = pagerState.currentPage + pagerState.currentPageOffsetFraction
                        val floor = kotlin.math.floor(page).toInt()
                        val interp = com.nlhaiuy.asplayer.core.tabIndicatorInterpolation(
                            floor, page - floor, bounds.size,
                        )
                        val from = bounds[interp.from]!!
                        val to = bounds[interp.to]!!
                        centerPx = from.first + (to.first - from.first) * interp.fraction
                        capsuleWidthPx = (from.second + padPx) +
                            ((to.second + padPx) - (from.second + padPx)) * interp.fraction
                    }
                    val widthPx = if (measuredAll) capsuleWidthPx.toInt().coerceAtMost(rowWidthPx) else 0
                    val xPx = if (measuredAll) tabIndicatorCapsuleX(centerPx.toInt(), widthPx, rowWidthPx) else 0
                    val placeable = measurable.measure(Constraints.fixed(widthPx, capsuleHeightPx))
                    layout(constraints.maxWidth, capsuleHeightPx) { placeable.place(xPx, 0) }
                }
                .background(TabTokens.selectedContainer, TabTokens.shape),
        )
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
                // 无涟漪（indication = null），胶囊滑动本身即点击反馈。
                Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
                    val source = remember { MutableInteractionSource() }
                    val pressed by source.collectIsPressedAsState()
                    val scale by androidx.compose.animation.core.animateFloatAsState(
                        if (pressed) 0.95f else 1f,
                        label = "tabPressScale",
                    )
                    Box(
                        Modifier
                            .height(TabTokens.height)
                            .graphicsLayer { scaleX = scale; scaleY = scale }
                            .clip(TabTokens.shape)
                            .selectable(
                                selected = index == selected,
                                interactionSource = source,
                                indication = null,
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
                            modifier = Modifier.onPlaced { coords ->
                                val center = coords.positionInRoot().x - measured.rowOriginX + coords.size.width / 2f
                                val entry = center to coords.size.width.toFloat()
                                if (index < measured.bounds.size && measured.bounds[index] != entry) {
                                    measured.bounds[index] = entry
                                    boundsVersion.intValue++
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

/**
 * 快捷卡片粉彩配色单一来源：按语义固定色相（参考 Google Play 分类粉彩图标底取色后
 * 调整对比度，图标对底均 ≥5:1），是入口身份标识，不跟封面取色走；
 * 深色模式用深色粉彩底+浅色图标，不直接套浅色。
 */
internal object ShortcutColors {
    val discover = TileColors(Color(0xFFC9EEF2), Color(0xFF0B6B74), Color(0xFF0E3A3F), Color(0xFF8FE3EA))
    val progress = TileColors(Color(0xFFFBE3C5), Color(0xFF8A4B08), Color(0xFF4A2E10), Color(0xFFFFC98A))
    val favorites = TileColors(Color(0xFFFBD3E0), Color(0xFF9D174D), Color(0xFF4A1530), Color(0xFFFFA8C5))
    val list = TileColors(Color(0xFFE2D9FB), Color(0xFF4C2E9E), Color(0xFF2E2160), Color(0xFFC4B5FD))
    val history = TileColors(Color(0xFFDCE6EC), Color(0xFF33475B), Color(0xFF26343F), Color(0xFFAFC6D8))
}

/** 快捷卡片的文字/图标/底形/配色单一来源：各分区只传点击行为，语义相同的卡片不再各写一份。 */
internal fun discoverTile(label: com.nlhaiuy.asplayer.core.UiText, onClick: () -> Unit) = Tile(label, R.drawable.ic_explore_rounded_fill0, ShortcutShapes.discover, ShortcutColors.discover, onClick)
internal fun progressTile(onClick: () -> Unit) = Tile(com.nlhaiuy.asplayer.core.UiText.Res(R.string.collapsing_progress_tile_1), R.drawable.ic_checklist_rounded_fill0, ShortcutShapes.progress, ShortcutColors.progress, onClick)
internal fun favoritesTile(onClick: () -> Unit) = Tile(com.nlhaiuy.asplayer.core.UiText.Res(R.string.playback_service_lyrics_enabled_2), R.drawable.ic_favorite_rounded_fill0, ShortcutShapes.progress, ShortcutColors.favorites, onClick)
internal fun listTile(onClick: () -> Unit) = Tile(com.nlhaiuy.asplayer.core.UiText.Res(R.string.collapsing_list_tile_1), R.drawable.ic_queue_music_rounded_fill0_automirrored, ShortcutShapes.list, ShortcutColors.list, onClick)
internal fun historyTile(onClick: () -> Unit) = Tile(com.nlhaiuy.asplayer.core.UiText.Res(R.string.collapsing_history_tile_1), R.drawable.ic_history_rounded_fill0, ShortcutShapes.history, ShortcutColors.history, onClick)

/** 当前折叠头状态，测试工具算总位移（收卡片 + 橡皮筋）用。 */
internal val LocalCollapsingHeader = compositionLocalOf<CollapsingHeaderState?> { null }

/**
 * 折叠列表页脚手架（音声库/在线/站点共用一套）：纵向 nestedScroll 收起快捷卡片。
 * 内容区不再套常驻折叠拖拽：那层拖拽会抢走慢滑、把收完卡片后的余量丢弃，
 * 慢滑不进橡皮筋、快滑靠惯性回弹，快慢走两条路径。统一走列表自己的
 * scrollable + nestedScroll + overscroll，慢滑余量和快滑惯性都进同一套橡皮筋。
 * 状态（折叠、当前列表）由调用方提升传入。
 */
@Composable
internal fun CollapsingListPage(
    collapse: CollapsingHeaderState,
    list: () -> androidx.compose.foundation.gestures.ScrollableState?,
    header: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier.fillMaxSize()
            .nestedScroll(collapse.connection),
    ) {
        Box(Modifier.fadesForDetail()) { header() }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            CompositionLocalProvider(LocalCollapsingHeader provides collapse) { content() }
        }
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
    // 页真的变化且停稳后才回调外部状态：动画中途回调会触发整屏状态更新+新页装载，
    // 正好卡在色块移动的那一帧（诊断实测单帧 33-75ms、色块跳 56-197px）。
    // 每页数据独立预组合，延迟同步不影响页面内容，只影响外部选中记录的时机。
    var previousPage by remember { mutableIntStateOf(pagerState.currentPage) }
    val selectedNow by androidx.compose.runtime.rememberUpdatedState(selectedIndex)
    val enabledNow by androidx.compose.runtime.rememberUpdatedState(enabled)
    // 回调同样转最新：调用方 lambda 捕获 mode/列表等会变的状态，只抓首帧会把
    // 滑页签写到旧目的地（审计 12，Online 搜索模式切换可达）
    val onPageSelectedNow by androidx.compose.runtime.rememberUpdatedState(onPageSelected)
    LaunchedEffect(pagerState) {
        androidx.compose.runtime.snapshotFlow {
            if (pagerState.isScrollInProgress) null else pagerState.currentPage
        }.collect { settled ->
            if (settled != null) {
                if (enabledNow && settled != previousPage && settled != selectedNow) onPageSelectedNow(settled)
                previousPage = settled
            }
        }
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

/**
 * 列表挂上“下拉先展开折叠头”：列表到顶后继续下拉，先把头展开，
 * 展开完的余量才交给橡皮筋 overscroll 触发刷新（见 [CollapsingHeaderState.expandFirstConnection]）。
 */
@Composable
internal fun Modifier.expandHeaderFirst(
    collapse: CollapsingHeaderState,
    state: androidx.compose.foundation.lazy.grid.LazyGridState,
): Modifier = nestedScroll(
    remember(collapse, state) {
        collapse.expandFirstConnection { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }
    },
)

@Composable
internal fun Modifier.expandHeaderFirst(
    collapse: CollapsingHeaderState,
    state: androidx.compose.foundation.lazy.LazyListState,
): Modifier = nestedScroll(
    remember(collapse, state) {
        collapse.expandFirstConnection { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }
    },
)
