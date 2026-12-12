@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    return remember(scope, behavior) { CollapsingHeaderState(behavior, scope) }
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

internal class Tile(val label: String, val icon: ImageVector, val cover: String?, val onClick: () -> Unit)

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

/** 封面按静止宽度排版再横向拉伸到卡片现在的宽度，按压变宽时封面跟着拉，不重新裁切。 */
private fun Modifier.stretchedFromWidth(restingWidthPx: Int) = layout { measurable, constraints ->
    if (restingWidthPx <= 0) {
        val p = measurable.measure(constraints)
        return@layout layout(p.width, p.height) { p.place(0, 0) }
    }
    val p = measurable.measure(constraints.copy(minWidth = restingWidthPx, maxWidth = restingWidthPx))
    val width = constraints.constrainWidth(restingWidthPx)
    layout(width, p.height) {
        p.placeWithLayer(0, 0) {
            scaleX = width / restingWidthPx.toFloat()
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
        }
    }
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
        val poly = when (index) {
            0 -> MaterialShapes.Clover4Leaf
            1 -> MaterialShapes.Square
            2 -> MaterialShapes.Pentagon
            else -> MaterialShapes.Cookie6Sided
        }
        val tileColor = MaterialTheme.colorScheme.surfaceContainer
        Surface(
            onClick = tile.onClick,
            interactionSource = source,
            modifier = Modifier.weight(1f).fillMaxHeight().animateWidth(source),
            shape = shape,
            color = Color.Transparent,
        ) {
            Box(Modifier.drawBehind { drawRect(tileColor) }) {
                // 封面换了、有了或没了都淡入淡出，不生硬跳变（和 Sona 一样用 Crossfade）
                androidx.compose.animation.Crossfade(
                    targetState = tile.cover,
                    modifier = Modifier.matchParentSize(),
                    label = "tileCover",
                ) { id ->
                    if (id != null) {
                        Box(Modifier.fillMaxSize().stretchedFromWidth(restingWidthPx)) {
                            // 封面本身高斯模糊（官方 Modifier.blur，RenderEffect 需 API 31+），
                            // 再叠一层半透明 surface 保可读；文字与图标在模糊层之上，不参与模糊。
                            // API 31 以下 blur 无效，降级为更厚的半透明底色（原来的蒙板做法）。
                            val canBlur = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
                            Cover(
                                id,
                                Modifier.matchParentSize().then(
                                    if (canBlur) Modifier.blur(16.dp, BlurredEdgeTreatment.Unbounded) else Modifier,
                                ),
                                corner = 0.dp,
                            )
                            val overlay = MaterialTheme.colorScheme.surface
                                .copy(alpha = if (canBlur) 0.35f else 0.6f)
                            Box(Modifier.matchParentSize().drawBehind { drawRect(overlay) })
                        }
                    }
                }
                Column(
                    Modifier.shiftedWithWidth(restingWidthPx).height(64.dp).padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 9.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(
                        Modifier.size(28.dp).background(MaterialTheme.colorScheme.primaryContainer, poly.toShape()),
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
        }
    },
    menuContent = {},
)

/** 页签：Material 3 的 [FilterChip]，去掉描边和未选中的底色，只有选中的是整块药丸，和 Sona 的页签一致。 */
@Composable
internal fun SonaTab(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    androidx.compose.material3.FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        modifier = modifier,
        shape = CircleShape,
        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        border = null,
    )
}
