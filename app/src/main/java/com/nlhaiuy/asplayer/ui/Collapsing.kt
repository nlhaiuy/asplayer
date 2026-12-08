@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.drawBehind
import com.nlhaiuy.asplayer.data.OnlineClient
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

    /** 列表能滚动时才允许收起：内容不够长或没有作品时收起了就没法再展开。 */
    var canCollapse: () -> Boolean = { true }

    fun collapseBy(delta: Float): Float {
        settleJob?.cancel()
        if (delta < 0f && !canCollapse()) return 0f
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

internal class Tile(val label: String, val icon: ImageVector, val selected: Boolean, val coverId: Long?, val onClick: () -> Unit)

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
 * 快捷入口：完全按 Material 3 标准——ButtonGroup 里放 ToggleButton，每个用 Modifier.weight + animateWidth(interactionSource)，
 * 形状用 ToggleButton 默认的。按下变宽、相邻让位、选中形状变化都是 Material 自己的行为。
 */
@Composable
internal fun ShortcutRow(tiles: List<Tile>, modifier: Modifier = Modifier) {
    ButtonGroup(
        overflowIndicator = {},
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        tiles.forEach { tile ->
            customItem(
                buttonGroupContent = {
                    val source = remember { MutableInteractionSource() }
                    androidx.compose.material3.ToggleButton(
                        checked = tile.selected,
                        onCheckedChange = { tile.onClick() },
                        modifier = Modifier.weight(1f).animateWidth(source),
                        interactionSource = source,
                    ) {
                        Icon(tile.icon, null, Modifier.size(androidx.compose.material3.ToggleButtonDefaults.IconSize))
                        androidx.compose.foundation.layout.Spacer(Modifier.size(androidx.compose.material3.ToggleButtonDefaults.IconSpacing))
                        Text(tile.label, maxLines = 1)
                    }
                },
                menuContent = {},
            )
        }
    }
}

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
