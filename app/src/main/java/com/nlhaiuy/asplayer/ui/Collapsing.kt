@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.core.animate
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.unit.constrainHeight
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
import androidx.compose.ui.text.font.FontWeight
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
 * 移植自 Sona 的 CollapsingHeaderState：列表上滑时先收起头部、再滚列表；
 * 下滑时先把列表滚回顶部、再展开头部；松手停在一半时弹到更近的一端。头部边收边淡出。
 */
@Stable
internal class CollapsingHeaderState(private val scope: CoroutineScope) {
    var heightPx by mutableIntStateOf(0)
    private var collapsedPx by mutableFloatStateOf(0f)
    private var settleJob: Job? = null

    val rangePx: Float get() = heightPx.toFloat()
    val offsetPx: Float get() = collapsedPx.coerceIn(0f, rangePx)
    val fraction: Float get() = if (rangePx == 0f) 0f else offsetPx / rangePx

    fun collapseBy(delta: Float): Float {
        settleJob?.cancel()
        val before = offsetPx
        collapsedPx = (before - delta).coerceIn(0f, rangePx)
        return before - collapsedPx
    }

    fun settle() {
        val from = offsetPx
        val range = rangePx
        if (from <= 0f || from >= range) return
        val target = if (from < range / 2) 0f else range
        settleJob = scope.launch { animate(from, target) { value, _ -> collapsedPx = value } }
    }

    fun open() {
        settleJob?.cancel()
        val from = offsetPx
        if (from > 0f) settleJob = scope.launch { animate(from, 0f) { value, _ -> collapsedPx = value } }
    }

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
            if (available.y < 0f) Offset(0f, collapseBy(available.y)) else Offset.Zero

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
            if (available.y > 0f) Offset(0f, collapseBy(available.y)) else Offset.Zero

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            settle()
            return Velocity.Zero
        }
    }
}

@Composable
internal fun rememberCollapsingHeaderState(): CollapsingHeaderState {
    val scope = rememberCoroutineScope()
    return remember(scope) { CollapsingHeaderState(scope) }
}

/** 头部随 [state] 收起：高度缩小、内容在剩下的高度里被裁掉，前半程淡出。 */
internal fun Modifier.collapsingHeader(state: CollapsingHeaderState): Modifier =
    clipToBounds()
        .layout { measurable, constraints ->
            val placeable = if (state.offsetPx == 0f) {
                measurable.measure(constraints.copy(maxHeight = Constraints.Infinity)).also { state.heightPx = it.height }
            } else {
                val height = (state.heightPx - state.offsetPx.roundToInt()).coerceAtLeast(0)
                measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
            }
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
        .graphicsLayer { alpha = 1f - min(state.fraction * 2f, 1f) }

internal class Tile(val label: String, val icon: ImageVector, val selected: Boolean, val onClick: () -> Unit)

/** Sona 首页的一排快捷入口：连接的按钮组，按住的卡片变宽，相邻的让位；行宽和内容位置都不变。 */
@Composable
internal fun ShortcutRow(tiles: List<Tile>, modifier: Modifier = Modifier) {
    // 行宽是按压时唯一不变的宽度，卡片静止时的宽度从它算，内容按这个宽度排版
    var rowWidthPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val gapPx = with(androidx.compose.ui.platform.LocalDensity.current) { 4.dp.roundToPx() }
    val resting = (rowWidthPx - gapPx * (tiles.size - 1)) / tiles.size
    ButtonGroup(
        overflowIndicator = {},
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .onSizeChanged { rowWidthPx = it.width },
        expandedRatio = 0.15f,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tiles.forEachIndexed { i, tile -> tileItem(tile, i, tiles.lastIndex, resting) }
    }
}



private class TileShape(val index: Int, val last: Int, val press: () -> Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density,
    ): androidx.compose.ui.graphics.Outline {
        val outer = androidx.compose.ui.unit.lerp(20.dp, 12.dp, press())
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

private fun ButtonGroupScope.tileItem(tile: Tile, index: Int, last: Int, restingWidthPx: Int) = customItem(
    buttonGroupContent = {
        val source = remember { MutableInteractionSource() }
        val pressed by source.collectIsPressedAsState()
        val press by androidx.compose.animation.core.animateFloatAsState(if (pressed) 1f else 0f, label = "tilePress")
        val shape = remember(index, last) { TileShape(index, last) { press } }
        val poly = when (index) {
            0 -> MaterialShapes.Clover4Leaf
            1 -> MaterialShapes.Square
            else -> MaterialShapes.Pentagon
        }
        Surface(
            onClick = tile.onClick,
            interactionSource = source,
            modifier = Modifier.weight(1f).height(64.dp).animateWidth(source),
            shape = shape,
            color = if (tile.selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        ) {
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
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    },
    menuContent = {},
)

/** Sona 的文字页签：选中是整块药丸，没选中只有文字。 */
@Composable
internal fun SonaTab(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalMinimumInteractiveComponentSize provides androidx.compose.ui.unit.Dp.Unspecified,
    ) {
        Surface(
            onClick = onClick,
            modifier = modifier.height(36.dp),
            shape = CircleShape,
            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
            contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            Box(Modifier.padding(horizontal = 18.dp), Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}
