package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.OnlineViewModel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** 分区页顶栏标题行高度：标题行、展开区的起点、滑选的坐标换算都读这一个值。 */
internal val HeaderBarHeight = 64.dp

/** 展开区每一项的高度。 */
internal val SourceItemHeight = 64.dp

/** 展开区最后一项下面留的空白，让高亮不贴着底部圆角。 */
private val SourceMenuBottomPadding = 8.dp

/** 展开时遮罩的最大不透明度。 */
private const val SCRIM_ALPHA = 0.32f

/** 滑选手指朝前方向的提前量（占一项高度的比例）：还没滑到下一项，高亮先吸过去。 */
private const val LEAD_FRACTION = 0.5f

/**
 * 分区菜单的状态：是否展开、手指指着哪一项、展开动画进度。
 * 进度由 [SourceMenuOverlay] 写入，滑选读它，保证没露出来的项选不中。
 */
@Stable
internal class SourceMenuState {
    var expanded by mutableStateOf(false)
    var hovered by mutableStateOf<Int?>(null)
    var reveal by mutableFloatStateOf(0f)

    fun close() {
        expanded = false
        hovered = null
    }
}

/** 展开区总高度（像素）：[count] 项加底部空白。 */
internal fun sourceMenuHeightPx(count: Int, itemPx: Float, bottomPx: Float): Float = count * itemPx + bottomPx

/**
 * 展开区这一刻该列哪些分区：展开着就跟着 [live]（当前分区之外的其他分区），收起动画里沿用 [previous]。
 * 松手选中一项会立刻改掉当前分区，收起动画还要跑一会儿：不冻住的话，被选中的那一格会在动画里换成别的分区名。
 */
internal fun <T> sourceMenuItems(expanded: Boolean, live: List<T>, previous: List<T>?): List<T> =
    if (expanded || previous == null) live else previous

/**
 * 手指在标题行坐标系里的纵坐标 [y] 对应展开区的第几项，不在任何一项上或那一项还没露出来则为 null。
 *
 * @param heading 手指的移动方向，向下 1、向上 -1：按“再往前一点”的位置判断，高亮提前吸过去
 * @param barPx 标题行高度，展开区紧接在它下面
 * @param revealedPx 展开动画已经露出的高度，项露出四分之一以上才能选
 */
internal fun sourceIndexAt(
    y: Float,
    heading: Float,
    itemPx: Float,
    barPx: Float,
    count: Int,
    revealedPx: Float,
): Int? {
    if (itemPx <= 0f) return null
    val index = floor((y + heading * itemPx * LEAD_FRACTION - barPx) / itemPx).toInt()
    if (index !in 0 until count) return null
    return if (index * itemPx + itemPx / 4f <= revealedPx) index else null
}

/**
 * 标题行整行的“按住下滑选分区”：往下拖过触摸阈值就展开，手指移到哪一项就高亮哪一项（带震动），
 * 松手切到那一项；滑回标题行上松手不切换、只收起。用 Initial 通道拿到手势，拖动开始后消费，
 * 所以从右边的按钮上起手也能滑，但不拖动的点击照常给按钮。
 */
@Composable
internal fun Modifier.sourceMenuGesture(
    menu: SourceMenuState,
    online: OnlineViewModel,
    navigator: Navigator,
): Modifier {
    val haptic = LocalHapticFeedback.current
    return pointerInput(menu, online, navigator) {
        val slop = viewConfiguration.touchSlop
        val itemPx = SourceItemHeight.toPx()
        val barPx = HeaderBarHeight.toPx()
        val bottomPx = SourceMenuBottomPadding.toPx()
        while (currentCoroutineContext().isActive) awaitPointerEventScope {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val others = SOURCES.filter { it.first != online.uiState.value.currentSource }
            val heightPx = sourceMenuHeightPx(others.size, itemPx, bottomPx)
            var dragging = false
            var hovered: Int? = null
            var lastY = down.position.y
            var heading = 1f
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    if (dragging) {
                        change.consume()
                        val picked = hovered
                        menu.close()
                        if (picked != null) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            selectSource(online, navigator, others[picked].first)
                        }
                    }
                    break
                }
                if (!dragging && change.position.y - down.position.y > slop * 0.5f) {
                    dragging = true
                    menu.expanded = true
                    lastY = change.position.y
                }
                if (dragging) {
                    change.consume()
                    val y = change.position.y
                    if (abs(y - lastY) > 0.5f) heading = if (y > lastY) 1f else -1f
                    lastY = y
                    val index = sourceIndexAt(y, heading, itemPx, barPx, others.size, menu.reveal * heightPx)
                    if (index != hovered) {
                        hovered = index
                        menu.hovered = index
                        if (index != null) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            }
        }
    }
}

/**
 * 左上角分区名：点一下展开其他分区，再点收起；展开时图标换成“收起”。
 * 按住下滑的手势在整个标题行上（[sourceMenuGesture]），不在这里。
 */
@Composable
internal fun SourceTitle(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.fillMaxHeight()
            .clip(RoundedCornerShape(28.dp))
            .clickable(
                onClickLabel = if (expanded) "收起分区" else "展开分区",
                role = Role.Button,
                onClick = onToggle,
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                Modifier.weight(1f, fill = false),
                style = unifiedTitleStyle(MaterialTheme.typography.headlineSmall),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                if (expanded) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore,
                if (expanded) "收起分区" else "切换音声库",
                Modifier.padding(start = 4.dp).size(22.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/**
 * 分区菜单的展开层：盖在分区页上，从标题行下沿开始，下面的内容不动、被遮罩压暗，点遮罩收起，返回键先收起。
 * 展开区按进度从上往下露出（项的位置不变，只是被裁掉），滑选据此只选已露出的项。
 * 要放在 [CollapsingListPage] 之后、同一个 Box 里；标题行本身不在遮罩范围内。
 */
@Composable
internal fun SourceMenuOverlay(
    menu: SourceMenuState,
    online: OnlineViewModel,
    navigator: Navigator,
    modifier: Modifier = Modifier,
) {
    val reveal by animateFloatAsState(
        if (menu.expanded) 1f else 0f,
        spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow),
        label = "sourceReveal",
    )
    SideEffect { menu.reveal = reveal.coerceIn(0f, 1f) }
    if (menu.expanded) {
        androidx.navigationevent.compose.NavigationBackHandler(
            state = androidx.navigationevent.compose.rememberNavigationEventState(
                androidx.navigationevent.NavigationEventInfo.None,
            ),
            isBackEnabled = true,
            onBackCompleted = { menu.close() },
        )
    }
    if (reveal <= 0f && !menu.expanded) return
    val state by online.uiState.collectAsStateWithLifecycle()
    // 收起动画里不跟着当前分区变：选中的那格不会换字，见 sourceMenuItems
    val shown = remember { arrayOfNulls<List<Pair<String, String>>>(1) }
    val others = sourceMenuItems(menu.expanded, SOURCES.filter { it.first != state.currentSource }, shown[0])
    shown[0] = others
    Box(modifier.fillMaxSize().statusBarsPadding().padding(top = HeaderBarHeight)) {
        Box(
            Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = SCRIM_ALPHA * reveal.coerceIn(0f, 1f)))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { menu.close() },
        )
        Surface(
            Modifier.fillMaxWidth().revealFromTop(reveal),
            shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.fillMaxWidth().padding(bottom = SourceMenuBottomPadding)) {
                others.forEachIndexed { index, (key, label) ->
                    SourceItem(label, hovered = menu.hovered == index) {
                        menu.close()
                        selectSource(online, navigator, key)
                    }
                }
            }
        }
    }
}

/** 展开区的一项：文字与标题左对齐；手指指着它（滑选）时高亮，切换和清除都是立即的，不做渐变。 */
@Composable
private fun SourceItem(label: String, hovered: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(SourceItemHeight)
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .then(if (hovered) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = unifiedTitleStyle(MaterialTheme.typography.headlineSmall))
    }
}

/** 内容按完整高度排版，只露出上面的 [fraction]：项的位置固定，滑选的坐标换算才对得上。 */
private fun Modifier.revealFromTop(fraction: Float): Modifier =
    clipToBounds().layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val height = (placeable.height * fraction.coerceIn(0f, 1f)).roundToInt()
        layout(placeable.width, height) { placeable.place(0, 0) }
    }
