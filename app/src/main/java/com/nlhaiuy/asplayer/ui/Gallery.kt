package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nlhaiuy.asplayer.R
import com.nlhaiuy.asplayer.core.FileTree
import kotlinx.coroutines.launch
import me.saket.telephoto.zoomable.DynamicZoomSpec
import me.saket.telephoto.zoomable.EnabledZoomGestures
import me.saket.telephoto.zoomable.OverzoomEffect
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.ZoomableState
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState

/*
 * 图片查看器与详情缩略图的共享元素转场（官方 AnimatedVisibility 覆盖层形态，
 * 同 SnackEditDetails 示例）：查看器不再走 Dialog 独立窗口（官方明确 Dialog
 * 不支持共享元素互通），而是注册到 AppRoot 的同窗口覆盖层宿主，详情留在
 * 下面不退出组合，滚动位置与缩略图条跟随状态都不丢。源缩略图在查看器打开
 * 期间隐藏（AnimatedVisibility 退出），与查看器当前页同键 sharedBounds 配对：
 * 点开从缩略图位置放大，翻页后关掉缩回当前张缩略图位置。
 * sharedBounds 而非 sharedElement：缩略图方形 Crop、查看器 Fit，视觉内容不同，
 * 靠 enter/exit 交叉淡变 + scaleToBounds(Crop) 做裁剪插值（官方对 ContentScale
 * 不自动动画的推荐替代）。时长/曲线与卡片↔详情共用 250ms emphasized decelerate。
 */

/** 共享键：owner 区分入口实例（封面/插画条/分组），index 是组内下标。 */
internal data class GallerySharedKey(val owner: String, val index: Int)

internal fun gallerySharedKey(owner: String, index: Int) = GallerySharedKey(owner, index)

/**
 * 查看器页是否启用共享：只有覆盖层进出转场期间、且是当前页才启用。
 * 稳态打开时禁用，翻页时源缩略图隐藏/显示的切换不会误触发一次飞行；
 * 相邻页禁用防与源端同键串扰（与卡片页签 isEnabled 策略一致）。
 */
internal fun galleryPageSharedEnabled(transitionRunning: Boolean, page: Int, currentPage: Int): Boolean =
    transitionRunning && page == currentPage

/**
 * 覆盖层转场是否进行中：点开首帧 transition.isRunning 可能还没翻真
 * （子动画刚注册），但 currentState(PreEnter) 与 targetState(Visible)
 * 已不同，此时就启用共享配对，飞行不比背景淡变晚起步；稳态打开
 * current==target==Visible 且无动画运行，禁用，翻页不误飞行。
 */
internal fun overlayTransitionActive(
    isRunning: Boolean,
    currentState: EnterExitState,
    targetState: EnterExitState,
): Boolean = isRunning || currentState != targetState

/** animateScrollToItem 居中偏移：负值把条目从视口起始边推向居中，首尾由框架钳制。 */
internal fun centerScrollOffset(viewportPx: Int, itemPx: Int): Int =
    if (viewportPx <= 0 || itemPx <= 0) 0 else -((viewportPx - itemPx) / 2)

/**
 * 条目是否已完整在视口内：完整可见就不滚动（点开已可见的图、翻页落点
 * 已在视野内时条不动）；部分可见或屏外才动画滚到居中。
 * offset 是条目相对视口起始边的偏移（layoutInfo 可见项给出）。
 */
internal fun isItemFullyVisible(offsetPx: Int, sizePx: Int, viewportPx: Int): Boolean =
    sizePx > 0 && viewportPx > 0 && offsetPx >= 0 && offsetPx + sizePx <= viewportPx

private val GalleryBoundsTransform = BoundsTransform { _, _ ->
    tween<Rect>(SHARED_BOUNDS_MS, easing = EmphasizedEnd)
}
private val GalleryResizeMode =
    SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Crop, Alignment.Center)

/*
 * 源缩略图的 AnimatedVisibility 必须有真实 enter/exit 转场（官方
 * AnimatedVisibility 共享示例源端 fadeIn/fadeOut）：转场为 None 时
 * 源端瞬间移除、两端配不上对（v2.0.904 真机「没有看到」根源）。
 * 覆盖层则相反：父级 AnimatedVisibility 不做整层淡变（enter/exit=None，
 * 官方 animateEnterExit 接法），只让背景/顶栏/网格用 animateEnterExit
 * 单独淡变，飞行图片不淡。v2.0.907 整层 fadeIn(250ms emphasized
 * decelerate) 前段过快：16ms 背景已 51% 不透明、50ms 78%，飞行
 * bounds 同曲线 16ms 已走完 51%，点开时详情上下文被背景迅速盖住、
 * 飞行前半程在首帧内完成，一眼看过去像没转场；返回时背景淡出
 * 露出详情、缩回尾段慢，反而看得清。背景/顶栏淡变改线性 250ms
 * （时长不变，只换曲线：50ms 时 20%、125ms 时 50%），随飞行渐显
 * 不盖住落点。子项 animateEnterExit 动画同样计入 transition，
 * isRunning/退出移除时机不变。源端不用官方示例的 scaleIn/scaleOut：
 * 照片飞行本身就是运动，缩放源缩略图会与飞行重影。
 */
internal val GalleryEnterTransition = fadeIn(tween(SHARED_BOUNDS_MS, easing = EmphasizedEnd))
internal val GalleryExitTransition = fadeOut(tween(SHARED_BOUNDS_MS, easing = EmphasizedEnd))

/** 覆盖层背景/顶栏/网格淡变：线性，与飞行同为 250ms，不抢先盖住详情。 */
internal val GalleryShellEnterTransition =
    fadeIn(tween(SHARED_BOUNDS_MS, easing = LinearEasing))
internal val GalleryShellExitTransition =
    fadeOut(tween(SHARED_BOUNDS_MS, easing = LinearEasing))

/** 源缩略图/查看器页共用的 sharedBounds 修饰。无共享作用域时原样返回（降级淡入淡出）。 */
@Composable
internal fun Modifier.gallerySharedBounds(
    owner: String?,
    index: Int,
    scope: AnimatedVisibilityScope,
    enabled: Boolean,
    corner: Dp,
): Modifier {
    val shared = LocalSharedScope.current
    if (shared == null || owner == null) return this
    val base = this
    return with(shared) {
        base.sharedBounds(
            sharedContentState = rememberSharedContentState(
                key = gallerySharedKey(owner, index),
                config = sharedConfig(enabled),
            ),
            animatedVisibilityScope = scope,
            enter = fadeIn(detailFadeSpec()),
            exit = fadeOut(detailFadeSpec()),
            boundsTransform = GalleryBoundsTransform,
            resizeMode = GalleryResizeMode,
            placeholderSize = SharedTransitionScope.PlaceholderSize.AnimatedSize,
            // 飞行全程在共享覆盖层最上层渲染（与卡片↔详情顶栏同层级
            // 2f）：不受父级淡变/裁剪，点开返回都一眼可见
            renderInOverlayDuringTransition = true,
            zIndexInOverlay = 2f,
            clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(corner)),
        )
    }
}

/** 覆盖层内容：[sharedEnabled] 为覆盖层转场进行中，[visible] 为目标显隐。 */
internal typealias GalleryOverlayContent =
    @Composable AnimatedVisibilityScope.(sharedEnabled: Boolean, visible: Boolean) -> Unit

internal class GalleryOverlayEntry(val id: String) {
    var visible by mutableStateOf(false)
    var content by mutableStateOf<GalleryOverlayContent?>(null)
    var onExited: () -> Unit = {}
}

/**
 * 同窗口全屏覆盖层宿主状态：查看器/分组网格注册进来，AppRoot 在
 * SharedTransitionLayout 内、页面之上统一渲染。注册顺序即叠放顺序
 * （网格先注册、查看器后注册，查看器在网格之上）。
 */
internal class GalleryOverlayHolder {
    val entries = mutableStateListOf<GalleryOverlayEntry>()
    val anyVisible: Boolean get() = entries.any { it.visible }
}

internal val LocalGalleryOverlay = staticCompositionLocalOf<GalleryOverlayHolder?> { null }

/** 把全屏覆盖层注册到根宿主；调用方保持组合到退出动画结束（onExited 后再清数据）。 */
@Composable
internal fun GalleryOverlay(
    id: String,
    visible: Boolean,
    onExited: () -> Unit = {},
    content: GalleryOverlayContent,
) {
    val holder = LocalGalleryOverlay.current
    if (holder == null) {
        // 无宿主（预览/测试）：就地 AnimatedVisibility，共享配对仍成立但不覆盖全屏
        AnimatedVisibility(visible, enter = EnterTransition.None, exit = ExitTransition.None) {
            content(
                overlayTransitionActive(transition.isRunning, transition.currentState, transition.targetState),
                visible,
            )
        }
        return
    }
    val entry = remember(holder, id) {
        holder.entries.firstOrNull { it.id == id }
            ?: GalleryOverlayEntry(id).also { holder.entries.add(it) }
    }
    SideEffect {
        entry.visible = visible
        entry.content = content
        entry.onExited = onExited
    }
    DisposableEffect(holder, entry) {
        onDispose { holder.entries.remove(entry) }
    }
}

/** AppRoot 渲染：每个注册覆盖层一个 AnimatedVisibility，父级不淡变，
 * 背景/顶栏由子项 animateEnterExit 淡变并驱动 transition 与共享配对。 */
@Composable
internal fun GalleryOverlayHost(holder: GalleryOverlayHolder) {
    holder.entries.forEach { entry ->
        key(entry.id) {
            AnimatedVisibility(
                visible = entry.visible,
                enter = EnterTransition.None,
                exit = ExitTransition.None,
            ) {
                val content = entry.content
                if (content != null) {
                    content(
                        overlayTransitionActive(
                            transition.isRunning,
                            transition.currentState,
                            transition.targetState,
                        ),
                        entry.visible,
                    )
                }
                LaunchedEffect(transition.currentState) {
                    if (transition.currentState == EnterExitState.PostExit) entry.onExited()
                }
            }
        }
    }
}

/**
 * 全屏覆盖层壳：与旧 FullscreenDialog 同外观（surface 背景、居中标题、右上关闭、
 * statusBarsPadding），但在主窗口内。背景与顶栏随覆盖层转场淡变，图片本身
 * 走共享飞行不淡。返回键由内容自己接（Nav3Back），壳只管关闭按钮。
 */
@Composable
private fun AnimatedVisibilityScope.FullscreenOverlayShell(
    title: String,
    onClose: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    // 背景/顶栏用 animateEnterExit 单独线性淡变（官方接法），不随
    // 父级整层淡变；飞行图片在共享覆盖层渲染、全程不透明在最上层。
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.animateEnterExit(
                enter = GalleryShellEnterTransition,
                exit = GalleryShellExitTransition,
                label = "galleryShellBackground",
            ).fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
        )
        content()
        Row(
            Modifier.align(Alignment.TopCenter)
                .animateEnterExit(
                    enter = GalleryShellEnterTransition,
                    exit = GalleryShellExitTransition,
                    label = "galleryShellTopBar",
                )
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.size(48.dp))
            Text(
                title,
                Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClose) {
                Icon(
                    painterResource(R.drawable.ic_close_rounded_fill0),
                    stringResource(R.string.common_close),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/**
 * 作品里的插图：一排可横向滚动的缩略图，点一张进入全屏查看。
 * LazyRow 懒加载（张数无界只组合可见项），[selectedIndex] 是查看器当前页
 * （单一来源在调用方）：条用官方 animateScrollToItem 动画滚到那张居中
 * （不描边高亮），关掉查看器回到详情时已停在当前图位置，也是共享转场落点。
 * 查看器打开期间当前张源缩略图隐藏，与查看器页共享配对。
 */
@Composable
internal fun ImageStrip(
    urls: List<String>,
    thumbSize: Dp = 104.dp,
    selectedIndex: Int? = null,
    viewerOpen: Boolean = false,
    sharedOwner: String? = null,
    onOpen: (Int) -> Unit,
) {
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    LaunchedEffect(selectedIndex) {
        val index = selectedIndex ?: return@LaunchedEffect
        if (index !in urls.indices) return@LaunchedEffect
        val viewport = listState.layoutInfo.viewportSize.width
        // 已完整可见不滚动：点开视野内的图、不翻页关掉，条保持原位
        val visibleItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
        if (visibleItem != null &&
            isItemFullyVisible(visibleItem.offset, visibleItem.size, viewport)
        ) {
            return@LaunchedEffect
        }
        val thumbPx = with(density) { thumbSize.roundToPx() }
        listState.animateScrollToItem(index, centerScrollOffset(viewport, thumbPx))
    }
    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(urls, key = { index, url -> "$index:$url" }, contentType = { _, _ -> "image" }) { index, url ->
            val selected = index == selectedIndex
            Box(Modifier.size(thumbSize)) {
                AnimatedVisibility(
                    visible = !(viewerOpen && selected),
                    enter = GalleryEnterTransition,
                    exit = GalleryExitTransition,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(
                        Modifier.fillMaxSize()
                            .gallerySharedBounds(sharedOwner, index, this@AnimatedVisibility, enabled = true, corner = 12.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            // 当前张不描边高亮（林原要求），只留无障碍 selected 语义
                            .then(
                                if (selected) {
                                    Modifier.semantics { this.selected = true }
                                } else {
                                    Modifier
                                },
                            )
                            .clickable { onOpen(index) },
                    ) {
                        // 缓存键与查看器同为 url（官方异步图共享要求）：查看器
                        // placeholder 直接命中已解码缩略图，转场不闪空白
                        RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, decodePx = 360, cacheKey = url, description = stringResource(R.string.gallery_image_strip_1, index + 1))
                    }
                }
            }
        }
    }
}

/**
 * 全屏看图：左右翻页，双指/双击缩放（以手势/点击位置为中心），返回键或右上角关闭。
 * 同窗口覆盖层 + 共享元素：点开从源缩略图放大，关掉缩回当前张。
 * 放大状态关闭先还原再缩回。调用方保持组合到 [onExited] 再清数据。
 */
@Composable
internal fun ImageViewer(
    urls: List<String>,
    start: Int,
    visible: Boolean,
    sharedOwner: String,
    onPageChange: (Int) -> Unit = {},
    onClose: () -> Unit,
    onExited: () -> Unit = {},
) {
    GalleryOverlay(id = "$sharedOwner-viewer", visible = visible, onExited = onExited) { sharedEnabled, overlayVisible ->
        val scope = this
        val pager = rememberPagerState(start.coerceIn(0, (urls.size - 1).coerceAtLeast(0))) { urls.size }
        // 当前页单一来源在调用方：翻页落定后回传，详情缩略图条/网格据此
        // 跟随滚动+高亮，源缩略图隐藏切换也跟它走
        LaunchedEffect(pager) {
            snapshotFlow { pager.settledPage }.collect { onPageChange(it) }
        }
        val coroutineScope = rememberCoroutineScope()
        var activeZoomState by remember { mutableStateOf<ZoomableState?>(null) }
        var closingReset by remember { mutableStateOf(false) }
        fun requestClose() {
            if (closingReset) return
            val state = activeZoomState
            val userZoom = state?.contentTransformation?.scaleMetadata?.userZoom ?: 1f
            if (state != null && userZoom.isFinite() && userZoom > 1.01f) {
                // 放大状态先还原（期间关平移防误滑翻页），落定再关，共享缩回不带缩放
                closingReset = true
                coroutineScope.launch {
                    state.resetZoom()
                    closingReset = false
                    onClose()
                }
            } else {
                onClose()
            }
        }
        Nav3Back(enabled = overlayVisible) { requestClose() }
        FullscreenOverlayShell(
            title = "${pager.currentPage + 1} / ${urls.size}",
            onClose = ::requestClose,
        ) {
            // beyondViewportPageCount = 1 与 Telephoto 官方示例一致：相邻页保持
            // 组合，翻页时图片已就绪，非当前页的缩放重置也能及时执行。
            HorizontalPager(
                pager,
                Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
                key = { it },
            ) { page ->
                val url = urls[page.coerceIn(0, urls.lastIndex)]
                // 缩放状态按 url 记：同一页位置换图（列表变化）不继承上一张的缩放（审计 23）
                key(url) {
                    ZoomableImage(
                        url,
                        isActivePage = !shouldResetZoomOnPageChange(pager.settledPage, page),
                        modifier = Modifier.gallerySharedBounds(
                            sharedOwner,
                            page,
                            scope,
                            enabled = galleryPageSharedEnabled(sharedEnabled, page, pager.settledPage),
                            corner = 0.dp,
                        ),
                        externalResetting = closingReset && page == pager.settledPage,
                        onZoomState = { activeZoomState = it },
                    )
                }
            }
        }
    }
}

/**
 * 双击目标倍数：固定 2.5 倍，以点击位置为中心；再双击还原。
 *
 * 倍数基准是屏幕适配后的大小（Telephoto 的 userZoom，适配大小为 1），不是图片
 * 原始像素。Telephoto 的 zoomTo 与 ZoomSpec.maximum 的 factor 都是相对原始
 * 像素的绝对倍数，直接传 2.5 / 5 会让不同分辨率的图实际放大程度不一：
 * 400px 图适配倍数已达 2.7，双击 zoomTo(2.5) 甚至比适配大小还小；
 * 3000px 图双击会放大到约 6.9 倍、捏合上限约 14 倍。所以双击用 zoomTo
 * 传「目标适配倍数 × 初始适配倍数」，捏合上限用 DynamicZoomSpec 按初始
 * 适配倍数换算。zoomBy 的基准在库里有已知问题（相对当前 userZoom 而非
 * finalZoom），不用它。
 */
internal const val DOUBLE_TAP_ZOOM_FACTOR = 2.5f

/** 捏合最大倍数，同样以适配后大小为基准。 */
internal const val MAX_ZOOM_FACTOR = 5f

/** 已放大到双击目标倍数或以上（包括捏合放大的）时双击还原，否则放大到目标倍数。入参为 userZoom。 */
internal fun doubleTapShouldReset(currentUserZoom: Float): Boolean =
    currentUserZoom.isFinite() && currentUserZoom >= DOUBLE_TAP_ZOOM_FACTOR - 0.05f

/**
 * 双击放大要传给 zoomTo 的绝对倍数 = 目标适配倍数 × 初始适配倍数
 * （initialScale = 适配后尺寸 / 原始尺寸）。initialScale 未就绪
 * （0/非有限）时按 1 算，退回 zoomTo(2.5)。
 */
internal fun doubleTapZoomToFactor(initialScale: Float): Float {
    val scale = initialScale.takeIf { it.isFinite() && it > 0f } ?: 1f
    return DOUBLE_TAP_ZOOM_FACTOR * scale
}

/** 初始适配倍数 = 适配后尺寸 / 原始尺寸（取长边，与库 recommend 的算法一致）；尺寸未就绪时为 1。 */
internal fun initialScaleFactor(scaledMaxDimension: Float, unscaledMaxDimension: Float): Float =
    if (scaledMaxDimension.isFinite() && unscaledMaxDimension.isFinite() &&
        scaledMaxDimension > 0f && unscaledMaxDimension > 0f
    ) {
        scaledMaxDimension / unscaledMaxDimension
    } else {
        1f
    }

/**
 * 捏合上限换算成 Telephoto 的绝对倍数：适配大小的 [MAX_ZOOM_FACTOR] 倍
 * = 初始适配倍数 × [MAX_ZOOM_FACTOR]。小图（初始倍数 >1）与库 recommend
 * 的自动修正结果相同，大图则把上限从原始像素的 5 倍收回到适配大小的 5 倍。
 */
internal fun maxZoomFactorForInitialScale(initialScale: Float): Float {
    val scale = initialScale.takeIf { it.isFinite() && it > 0f } ?: 1f
    return MAX_ZOOM_FACTOR * scale
}

/**
 * 非当前页是否应重置缩放。Telephoto 的 rememberZoomableState 是
 * rememberSaveable，页面离开组合时缩放/平移会被保存、翻回时恢复；
 * 官方 Recipes 明确要求 Pager 里对非当前页 resetZoom，否则翻回的图
 * 仍是放大状态、平移手势锁住翻页，左右滑动异常。
 */
internal fun shouldResetZoomOnPageChange(settledPage: Int, page: Int): Boolean =
    settledPage != page

/**
 * 双击复原动画期间关掉图片平移，让横向拖动直接给 Pager 翻页。
 *
 * resetZoom 默认规格是 spring(StiffnessMediumLow)，userZoom 从 2.5 回到
 * 1 要约 0.35 秒才降到 1.01、约 0.59 秒才完全落定；动画未结束前
 * userZoom 仍大于 1，库的 canConsumePanChange 判定拖动可被图片平移
 * 消费，Pager 收不到手势，表现为复原后立刻滑动不了、得等一下。
 * 复原期间只保留捏合/快速缩放（捏合仍可打断动画），平移关闭后
 * 拖动归 Pager，动画在后台继续落定；翻页后非当前页的无动画重置
 * 会把旧页直接归位。
 */
internal fun zoomGesturesWhileResetting(isResetting: Boolean): EnabledZoomGestures =
    if (isResetting) EnabledZoomGestures.ZoomOnly else EnabledZoomGestures.ZoomAndPan

@Composable
private fun ZoomableImage(
    url: String,
    isActivePage: Boolean,
    modifier: Modifier = Modifier,
    externalResetting: Boolean = false,
    onZoomState: (me.saket.telephoto.zoomable.ZoomableState) -> Unit = {},
) {
    // 缩放/平移交给 Telephoto：双击点哪放大哪、捏合以手势中心缩放、
    // 单指平移带惯性滑动、缩放越界橡皮筋回弹、超大图自动子采样分块
    // 解码（放大清晰不爆内存）。与 Pager 的手势仲裁在库内：能平移时
    // 图片消费拖动，未放大或已到边缘起手时让给 Pager 翻页。
    // 倍数都以适配后大小为基准（见 DOUBLE_TAP_ZOOM_FACTOR 注释）。
    // DynamicZoomSpec 与 ImageRequest 必须 remember 住：每次重组新建
    // 实例会让库的 dynamicZoomSpec 状态逐次失效、图片请求逐次重建。
    val zoomSpec = remember {
        DynamicZoomSpec { inputs ->
            val initialScale = initialScaleFactor(
                scaledMaxDimension = inputs.scaledContentBounds.size.maxDimension,
                unscaledMaxDimension = inputs.unscaledContentSize.maxDimension,
            )
            ZoomSpec(
                maxZoomFactor = maxZoomFactorForInitialScale(initialScale),
                overzoomEffect = OverzoomEffect.RubberBanding,
            )
        }
    }
    val zoomableState = rememberZoomableState(zoomSpec = zoomSpec)
    // 双击复原动画进行中：期间关平移，横向拖动直接翻页（见
    // zoomGesturesWhileResetting）。动画被捏合打断或翻页取消时
    // finally 都会恢复，不会把平移锁死。
    var isResetting by remember { mutableStateOf(false) }
    LaunchedEffect(isActivePage, zoomableState) {
        if (isActivePage) onZoomState(zoomableState)
    }
    LaunchedEffect(isActivePage) {
        if (!isActivePage) {
            // 官方接法：页离开当前位立即无动画重置，翻回时是未放大状态。
            zoomableState.resetZoom(animationSpec = SnapSpec())
        }
    }
    // 与详情封面同一解码框、同一缓存键：从详情点开直接命中已解码的
    // 同一张，不重新联网取（ASMRONE 封面查看器此前无缓存键、要重取，
    // 取不到就空白）；子采样从磁盘缓存的原图分块补清晰度。
    val decodeSize = rememberLargeImageDecodeSize()
    val context = LocalContext.current
    val request = remember(url, context, decodeSize) {
        ImageRequest.Builder(context)
            .data(url)
            .size(decodeSize.width, decodeSize.height)
            .crossfade(false)
            .memoryCacheKey(url)
            .placeholderMemoryCacheKey(url)
            .build()
    }
    ZoomableAsyncImage(
        model = request,
        contentDescription = stringResource(R.string.gallery_max_y_1),
        gestures = zoomGesturesWhileResetting(isResetting || externalResetting),
        state = rememberZoomableImageState(zoomableState),
        modifier = modifier.fillMaxSize(),
        contentScale = ContentScale.Fit,
        onDoubleClick = { state, centroid ->
            val metadata = state.contentTransformation.scaleMetadata
            if (doubleTapShouldReset(metadata.userZoom)) {
                isResetting = true
                try {
                    state.resetZoom()
                } finally {
                    isResetting = false
                }
            } else {
                state.zoomTo(
                    zoomFactor = doubleTapZoomToFactor(metadata.initialScale.scaleX),
                    centroid = centroid,
                )
            }
        },
    )
}

/** 图片分组显示的阈值：总数不超过它时保持一排横滑，超过才按文件夹分组进网格。 */
internal const val IMAGE_STRIP_LIMIT = 24

/**
 * 插画区内容：图片少时一排横滑（与旧版一致）；多时按文件夹分组，
 * 每组一行入口（缩略图预览 + 组名 + 张数），点进三列网格，翻页只在组内。
 * 网格与查看器都是同窗口覆盖层（不再 Dialog），网格内点开同样共享飞行，
 * 关掉查看器缩回网格当前张，返回再关网格回详情。
 */
@Composable
internal fun ImageGroupsSection(groups: List<FileTree.ImageGroup>, thumbSize: Dp = 104.dp) {
    val total = groups.sumOf { it.urls.size }
    // 本入口实例的共享 owner：同屏多组/多详情不串键
    val sharedOwner = remember { "gallery-" + java.util.UUID.randomUUID().toString() }
    var viewer by remember(groups) { mutableStateOf<Pair<List<String>, Int>?>(null) }
    var viewerVisible by remember(groups) { mutableStateOf(false) }
    var gridGroup by remember(groups) { mutableStateOf<FileTree.ImageGroup?>(null) }
    var gridVisible by remember(groups) { mutableStateOf(false) }
    // 查看器当前页单一来源：(正在看的那组 urls, 当前下标)。打开时写入
    // 起始张，翻页由 ImageViewer 回传更新；缩略图条/网格只读它跟随
    // 滚动+高亮，关掉查看器后仍保留，条停在当前图位置。
    var selected by remember(groups) { mutableStateOf<Pair<List<String>, Int>?>(null) }
    if (total <= IMAGE_STRIP_LIMIT) {
        val urls = groups.flatMap { it.urls }
        ImageStrip(
            urls,
            thumbSize,
            selectedIndex = selected?.takeIf { it.first == urls }?.second,
            viewerOpen = viewerVisible,
            sharedOwner = sharedOwner,
        ) {
            if (!viewerVisible) {
                selected = urls to it
                viewer = urls to it
                viewerVisible = true
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            groups.forEach { group ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable {
                            gridGroup = group
                            gridVisible = true
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    group.urls.take(3).forEach { url ->
                        Box(
                            Modifier.size(52.dp).clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                        ) {
                            RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, decodePx = 200)
                        }
                    }
                    Text(
                        "${group.label.text()} · ${group.urls.size}",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    // 分组网格覆盖层：先注册（在查看器之下）。数据保留到退出动画结束再清。
    GalleryOverlay(
        id = "$sharedOwner-grid",
        visible = gridVisible && gridGroup != null,
        onExited = { if (!gridVisible) gridGroup = null },
    ) { _, overlayVisible ->
        val group = gridGroup
        if (group != null) {
            val gridSelectedIndex = selected?.takeIf { it.first == group.urls }?.second
            val gridState = rememberLazyGridState()
            // 网格跟随查看器当前页：动画滚到当前张（尽量居中，不高亮），
            // 与缩略图条同一 selected 来源，也是共享缩回的落点。
            LaunchedEffect(gridSelectedIndex) {
                val index = gridSelectedIndex ?: return@LaunchedEffect
                val viewport = gridState.layoutInfo.viewportSize.height
                // 已完整可见不滚动，与缩略图条同规则
                val visibleItem = gridState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.index == index }
                if (visibleItem != null &&
                    isItemFullyVisible(visibleItem.offset.y, visibleItem.size.height, viewport)
                ) {
                    return@LaunchedEffect
                }
                val itemHeight = gridState.layoutInfo.visibleItemsInfo.firstOrNull()?.size?.height ?: 0
                gridState.animateScrollToItem(index, centerScrollOffset(viewport, itemHeight))
            }
            Nav3Back(enabled = overlayVisible && !viewerVisible) { gridVisible = false }
            val overlayScope = this
            FullscreenOverlayShell(
                title = "${group.label.text()} · ${group.urls.size}",
                onClose = { gridVisible = false },
            ) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(3),
                    // 网格内容随壳层线性淡变；查看器打开时网格转场不运行，
                    // 源缩略图共享飞行不受影响
                    modifier = with(overlayScope) {
                        Modifier.animateEnterExit(
                            enter = GalleryShellEnterTransition,
                            exit = GalleryShellExitTransition,
                            label = "galleryGrid",
                        )
                    }.fillMaxSize().statusBarsPadding()
                        .padding(start = 8.dp, end = 8.dp, top = 56.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    gridItemsIndexed(group.urls, key = { index, url -> "$index:$url" }, contentType = { _, _ -> "image" }) { index, url ->
                        val isSelected = index == gridSelectedIndex
                        Box(Modifier.aspectRatio(1f)) {
                            AnimatedVisibility(
                                visible = !(viewerVisible && isSelected),
                                enter = GalleryEnterTransition,
                                exit = GalleryExitTransition,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Box(
                                    Modifier.fillMaxSize()
                                        .gallerySharedBounds(sharedOwner, index, this@AnimatedVisibility, enabled = true, corner = 8.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.secondaryContainer)
                                        .then(
                                            if (isSelected) {
                                                Modifier.semantics { this.selected = true }
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .clickable {
                                            if (!viewerVisible) {
                                                selected = group.urls to index
                                                viewer = group.urls to index
                                                viewerVisible = true
                                            }
                                        },
                                ) {
                                    RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, decodePx = 360, cacheKey = url, description = stringResource(R.string.gallery_image_strip_1, index + 1))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    viewer?.let { (urls, start) ->
        ImageViewer(
            urls,
            start,
            visible = viewerVisible,
            sharedOwner = sharedOwner,
            onPageChange = { page -> selected = urls to page },
            onClose = { viewerVisible = false },
            onExited = { if (!viewerVisible) viewer = null },
        )
    }
}
