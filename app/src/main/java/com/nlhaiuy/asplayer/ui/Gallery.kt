package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.SharedTransitionScope.ResizeMode.Companion.scaleToBounds
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.core.SnapSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.BitmapImage
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.crossfade
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.SuccessResult
import coil3.request.maxBitmapSize
import coil3.size.Precision
import coil3.toAndroidUri
import com.nlhaiuy.asplayer.R
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.nlhaiuy.asplayer.core.FileTree
import me.saket.telephoto.zoomable.DoubleClickToZoomListener
import me.saket.telephoto.zoomable.DynamicZoomSpec
import me.saket.telephoto.zoomable.EnabledZoomGestures
import me.saket.telephoto.zoomable.HardwareShortcutsSpec
import me.saket.telephoto.zoomable.OverzoomEffect
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.ZoomableContentLocation
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.subsamplingimage.ImageBitmapOptions
import me.saket.telephoto.subsamplingimage.SubSamplingImage
import me.saket.telephoto.subsamplingimage.SubSamplingImageSource
import me.saket.telephoto.subsamplingimage.rememberSubSamplingImageState
import me.saket.telephoto.subsamplingimage.util.canBeSubSampled
import me.saket.telephoto.subsamplingimage.util.exists
import me.saket.telephoto.zoomable.zoomable
import androidx.compose.ui.graphics.asImageBitmap
import android.content.Context
import android.net.Uri
import coil3.Uri as CoilUri

/*
 * 图片查看器共享元素转场：一张图同时承担共享形变与缩放，不再两层接力。
 *
 * 选型对照（2026-12-25，先申报结构前提再选组件，逐项核源码）：
 * - Telephoto 0.19.0 ZoomableAsyncImage 全屏视口：子采样全，但
 *   sharedBounds 边界只能是全屏、不是 fitted 矩形；fitted 尺寸套它
 *   时 tile 按 fitted viewport 判可见，放大溢出留白区缺图，且内部
 *   强制 autoApply、外部插值会双重变换。contentPadding 是 viewport
 *   内部 padding（padded 区做减法），不能把 fitted 节点的手势/钳制
 *   扩到节点外。此前两层接力正是绕这个结构冲突，bug 多源于接力时序。
 * - Telephoto Modifier.zoomable(state, clipToBounds)：变换状态外露
 *   （contentTransformation、autoApplyTransformations=false），手势/
 *   惯性/橡皮筋/双击点位齐全。字面挂 fitted 节点不可行（viewport=
 *   节点尺寸，留白区手势死区、平移钳制对齐 fitted 边）；拆手势面与
 *   渲染节点可行：全屏 Box 挂 zoomable 只收手势不画图，内层唯一一
 *   张图挂 fitted sharedBounds，自己把 contentTransformation 应用到
 *   同一 graphicsLayer。代价：普通 Image 无子采样（见下）。
 * - Landscapist image-gallery 2.13.2：外层全屏页 sharedBounds + 内层
 *   ZoomablePlugin 两层接力，官方承认 Crop→Fit 跳变，放大缩回无
 *   处理、无惯性/橡皮筋，默认第二套加载引擎与 Coil cache 不共用。
 * - Scale 1.1.1-beta.4：三层接力（源隐藏→变换层重演→全屏层 alpha
 *   硬切），双击/捏合写死 4 倍，子采样与 Coil 割裂，长期 beta 无测试。
 * - ZoomImage 1.7.0：容器尺寸同时决定手势区/钳制/tile 可见区，
 *   fitted 与全屏不可兼得，变换不可直写、时钟不与形变同步。
 * 结论：用 Telephoto Modifier.zoomable 拆手势面/渲染节点，一张图
 * 一套变换；手写缩放删除。
 *
 * 一张图结构：唯一图片节点 size=fitted 矩形 + sharedBounds，内部
 * graphicsLayer 是唯一变换（transformOrigin=左上，倍数/平移由
 * Telephoto contentTransformation 换算，见 galleryZoomTranslation）；
 * setContentLocation(scaledInsideAndCenterAligned(fitted)) 使
 * baseZoom=1、钳制视口=全屏。打开形变、稳态缩放、放大直接缩回源
 * 缩略图同一节点同一变换：关闭瞬间快照倍数/平移，形变进度把倍数
 * 收到 1、平移收到 0，不经完整显示、不等待。数值：双击适配大小
 * 2.5 倍点哪放大哪、再双击还原完整显示，捏合中心上限 5 倍（固定
 * ZoomSpec，不随初始倍数漂移），形变 250ms、淡变 125ms。
 *
 * ImageMorph 遗留机制审计（官方 sharedBounds 能做的删繁就简）：
 * - RemeasureToBounds 删，换官方默认 scaleToBounds(Crop)：一张图无
 *   逐帧重排需求，稳定 fitted 布局图形缩放进动画矩形、Crop 裁溢出，
 *   等价中心裁剪逐渐展开；放大关闭时整个放大视口等比缩小。
 * - 成对圆角插值保留：官方不插值 clip 形状，本地 clip 只是两张
 *   不同裁剪叠化；半径由同一形变进度驱动，两端中途相遇。
 * - MorphGate 删：官方 AnimatedContent/Transition 支持中途改向，
 *   串行门只带来延迟与卡死风险；快速连点真机专项验同 key 配对。
 * - stagedChrome/widthFraction 删：顶栏/backdrop 普通
 *   animateEnterExit 125ms 淡变，与 250ms 形变解耦。
 * - OverlayClip 扩张删：放大时关 overlay/local 裁剪（官方默认不
 *   裁剪），缩放已进关闭进度，末帧恰为源缩略图，不靠扩张补偿。
 * 保留的单状态同帧翻转（源端与查看器端读同一状态）是配对前提，
 * 不是示例机制：注册表/SideEffect 延迟曾使返回配对窗口错过。
 *
 * 子采样原型（2026-12-25 林原选自定义 layout）：SubSamplingImage 是
 * 公开独立组件，但 viewport 只认自身布局尺寸、tile 按自身矩形判
 * 可见。外层仍是 fitted sharedBounds 节点，内层自定义 layout 把
 * SubSamplingImage 按全屏测量、偏移 -fittedTopLeft 放置，使其
 * onSizeChanged 拿到全屏、tile 按全屏判断；全屏手势面与它共用同一
 * ZoomableState（rememberSubSamplingImageState 强制 autoApply=false
 * 并把 contentLocation 覆盖为原图 unscaled，倍数基准按原图换算，
 * 见 galleryMaxZoomFactor）。Coil 胶水自复刻：execute 后 diskCache
 * snapshot 建 file source，SVG/GIF/AVIF/vector 退回普通图路径
 * （首次放大换 2 倍解码框）。子采样源就绪且未放大时才切换渲染，
 * 放大中就绪则等还原，避免变换语义中途切换跳变。放大关闭时按
 * 形变进度驱动 zoomState 本身（snap zoomTo/panBy），tile 选区随
 * 变换更新，不靠 graphicsLayer 复合（复合会露出快照视口外缺 tile）。
 * 比例未知走全屏 Fit 兜底整场不切换几何。
 * 自测：四入口打开返回、双击点位放大/还原、捏合中心/上限、拖动
 * 惯性、放大后边缘返回与 × 直接缩回、快速连点开关。
 */

/** 共享键：owner 区分入口实例（封面/插画条/分组），index 是组内下标。 */
internal data class GallerySharedKey(val owner: String, val index: Int)

internal fun gallerySharedKey(owner: String, index: Int) = GallerySharedKey(owner, index)

// 时长（林原定）：形变开/关统一 250ms，emphasized 曲线
// CubicBezier(0.2,0,0,1)；查看器淡入淡出统一 125ms。
internal const val GALLERY_MORPH_MS = 250
internal const val GALLERY_FADE_MS = 125
internal val GalleryMorphEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private val GalleryBoundsTransform = BoundsTransform { _, _ ->
    tween<Rect>(GALLERY_MORPH_MS, easing = GalleryMorphEasing)
}

/**
 * 图片完整显示的 fitted 矩形尺寸：在容器内按图片比例放大到贴边，
 * 横图宽贴边、竖图高贴边、方图短边贴边。比例未知/非法时返回容器
 * 尺寸（调用方走全屏 Fit 兜底）。纯逻辑，可测。
 */
internal fun galleryFittedSize(
    containerWidth: Float,
    containerHeight: Float,
    aspectRatio: Float?,
): Pair<Float, Float> {
    if (aspectRatio == null || aspectRatio <= 0f || !aspectRatio.isFinite() ||
        containerWidth <= 0f || containerHeight <= 0f
    ) {
        return containerWidth to containerHeight
    }
    val width = minOf(containerWidth, containerHeight * aspectRatio)
    return width to width / aspectRatio
}

/**
 * 源端与查看器 AnimatedVisibility 进出均为 None（ImageMorph/ProfileGallery
 * 同形态）：共享边界自己承担运动，淡变/滑动会让共享图脱离槽位。
 * 源槽尺寸由外层 Box/封面高度保留，返回落点不塌陷。
 */
internal val GalleryEnterTransition: EnterTransition = EnterTransition.None
internal val GalleryExitTransition: ExitTransition = ExitTransition.None

/** 分组网格壳层淡变：与查看器淡入淡出统一 125ms 线性。 */
internal val GalleryShellEnterTransition =
    fadeIn(tween(GALLERY_FADE_MS, easing = LinearEasing))
internal val GalleryShellExitTransition =
    fadeOut(tween(GALLERY_FADE_MS, easing = LinearEasing))

/** 圆角成对：每端向对方静止圆角旅行，中途相遇。 */
internal fun galleryCounterpartRadius(counterpart: Dp): Dp = counterpart

/** 成对圆角与形变同速 250ms，两端中途相遇。 */
internal fun galleryRadiusDurationMs(): Int = GALLERY_MORPH_MS

internal fun galleryRadiusSpec(): FiniteAnimationSpec<Dp> =
    tween(GALLERY_MORPH_MS, easing = GalleryMorphEasing)

/**
 * isMatchFound 首帧为 false：到达端先画 preMorph 圆角，匹配落地后才用
 * 动画值；无匹配的静止端画自身圆角。
 */
internal fun resolveGalleryRadius(
    isMatchFound: Boolean,
    currentState: EnterExitState,
    animated: Dp,
    rest: Dp,
    preMorph: Dp,
): Dp = when {
    isMatchFound -> animated
    currentState == EnterExitState.PreEnter -> preMorph
    else -> rest
}

@Composable
private fun rememberGalleryCornerRadius(
    scope: AnimatedVisibilityScope,
    sharedContentState: androidx.compose.animation.SharedTransitionScope.SharedContentState,
    rest: Dp,
    counterpart: Dp,
    preMorph: Dp,
): State<Dp> {
    val transition = scope.transition
    val animated = transition.animateDp(
        transitionSpec = {
            galleryRadiusSpec()
        },
        label = "galleryMorphRadius",
    ) { state ->
        if (state == EnterExitState.Visible) rest else counterpart
    }
    return remember(animated, sharedContentState, rest, preMorph) {
        derivedStateOf {
            resolveGalleryRadius(
                isMatchFound = sharedContentState.isMatchFound,
                currentState = transition.currentState,
                animated = animated.value,
                rest = rest,
                preMorph = preMorph,
            )
        }
    }
}

/**
 * 动态圆角 OverlayClip：每帧读半径，覆盖层裁剪跟随成对圆角。
 * 放大状态下 clipEnabled=false 返回全幅路径（等价官方默认不裁剪），
 * 放大直接关闭不被动画矩形硬裁；缩放已进关闭进度，末帧收回源边界。
 */
private class GalleryRoundedOverlayClip(
    private val radius: () -> Dp,
    private val clipEnabled: () -> Boolean = { true },
) : androidx.compose.animation.SharedTransitionScope.OverlayClip {
    private val path = Path()

    override fun getClipPath(
        sharedContentState: androidx.compose.animation.SharedTransitionScope.SharedContentState,
        bounds: Rect,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Path {
        path.reset()
        if (!clipEnabled()) {
            path.addRect(Rect(-100000f, -100000f, 100000f, 100000f))
            return path
        }
        val corner = with(density) { radius().toPx() }
        path.addRoundRect(RoundRect(bounds, CornerRadius(corner)))
        return path
    }
}

@Composable
private fun rememberGalleryOverlayClip(
    radius: State<Dp>,
    clipEnabled: () -> Boolean = { true },
): androidx.compose.animation.SharedTransitionScope.OverlayClip {
    val current = rememberUpdatedState(radius)
    val currentEnabled = rememberUpdatedState(clipEnabled)
    return remember {
        GalleryRoundedOverlayClip(
            radius = { current.value.value },
            clipEnabled = { currentEnabled.value() },
        )
    }
}

/**
 * 源端/查看器共用 sharedBounds：enter/exit None、官方默认
 * scaleToBounds(Crop)（稳定布局图形缩放、Crop 裁溢出，不逐帧重排）、
 * 形变 250ms、动态圆角 OverlayClip、graphicsLayer 读半径裁剪（不触发
 * 重组）。无共享作用域时原样返回。查看器端 overlayZIndex=1 在源端
 * 之上，关闭时新组合的源不盖缩回的查看器。放大时 clipEnabled=false
 * 同时放开 overlay 与本地裁剪，放大图溢出铺满屏幕。
 */
@Composable
internal fun Modifier.gallerySharedBounds(
    owner: String?,
    index: Int,
    scope: AnimatedVisibilityScope,
    restCorner: Dp,
    counterpartCorner: Dp,
    preMorphCorner: Dp = restCorner,
    overlayZIndex: Float = 0f,
    clipEnabled: () -> Boolean = { true },
): Modifier {
    val shared = LocalSharedScope.current
    if (shared == null || owner == null) return this
    val base = this
    return with(shared) {
        val sharedContentState = rememberSharedContentState(
            key = gallerySharedKey(owner, index),
        )
        val radius = rememberGalleryCornerRadius(
            scope = scope,
            sharedContentState = sharedContentState,
            rest = restCorner,
            counterpart = galleryCounterpartRadius(counterpartCorner),
            preMorph = preMorphCorner,
        )
        val overlayClip = rememberGalleryOverlayClip(radius, clipEnabled)
        base.sharedBounds(
            sharedContentState = sharedContentState,
            animatedVisibilityScope = scope,
            enter = EnterTransition.None,
            exit = ExitTransition.None,
            boundsTransform = GalleryBoundsTransform,
            resizeMode = scaleToBounds(ContentScale.Crop),
            renderInOverlayDuringTransition = true,
            zIndexInOverlay = overlayZIndex,
            clipInOverlayDuringTransition = overlayClip,
        ).graphicsLayer {
            clip = clipEnabled()
            shape = RoundedCornerShape(radius.value)
        }
    }
}

/** 查看器单状态：打开时整包写入，关闭写 null；AnimatedContent 退出内容
 * 保留本对象到共享转场结束，不需要 onExited 清数据。 */
internal data class GalleryViewerState(
    val owner: String,
    val index: Int,
    val url: String,
    val total: Int,
    val sourceCorner: Dp,
    /** 源端已加载图片的宽高比；未知为 null，查看器走全屏 Fit 兜底。 */
    val aspectRatio: Float? = null,
)

/** 分组网格单状态：与查看器分开持有，查看器打开期间网格留在下面。 */
internal data class GalleryGridState(
    val owner: String,
    val group: FileTree.ImageGroup,
)

/**
 * 查看器/网格状态持有者（AppRoot 创建，CompositionLocal 下传）。
 * 打开/关闭在事件里同步写 [viewer]/[grid]：源端 AnimatedVisibility 与
 * 宿主 AnimatedContent 读同一状态、同一帧翻转，配对窗口不错过。
 * 不是注册表：不存内容 lambda、不经 SideEffect 转发显隐。
 */
internal class GalleryHostState {
    var viewer by mutableStateOf<GalleryViewerState?>(null)
        private set
    var grid by mutableStateOf<GalleryGridState?>(null)
        private set

    val anyVisible: Boolean get() = viewer != null || grid != null

    fun openViewer(state: GalleryViewerState) {
        viewer = state
    }

    fun closeViewer() {
        viewer = null
    }

    fun openGrid(state: GalleryGridState) {
        grid = state
    }

    fun closeGrid() {
        grid = null
    }

    /** 源端是否正被查看器占用（同 owner 才隐藏）。 */
    fun isViewerOpen(owner: String): Boolean = viewer?.owner == owner
}

internal val LocalGalleryHost = staticCompositionLocalOf<GalleryHostState?> { null }

/**
 * AppRoot 宿主：网格与查看器各一个 AnimatedContent 单状态一进一出，
 * enter/exit None、sizeTransform=null；查看器层在网格层之上。
 * 退出内容由 AnimatedContent 保留到转场结束；快速开关靠官方
 * Transition 中途改向，不设串行门。
 */
@Composable
internal fun GalleryHost(host: GalleryHostState) {
    AnimatedContent(
        targetState = host.grid,
        transitionSpec = {
            ContentTransform(
                targetContentEnter = EnterTransition.None,
                initialContentExit = ExitTransition.None,
                targetContentZIndex = if (targetState == null) 0f else 1f,
                sizeTransform = null,
            )
        },
        label = "galleryGrid",
    ) { grid ->
        if (grid != null) {
            GalleryGridContent(host, grid)
        }
    }
    AnimatedContent(
        targetState = host.viewer,
        transitionSpec = {
            ContentTransform(
                targetContentEnter = EnterTransition.None,
                initialContentExit = ExitTransition.None,
                targetContentZIndex = if (targetState == null) 0f else 1f,
                sizeTransform = null,
            )
        },
        label = "galleryViewer",
    ) { viewer ->
        if (viewer != null) {
            ImageViewerContent(host, viewer)
        }
    }
}

/**
 * 全屏覆盖层壳：surface 背景、居中标题、右上关闭、statusBarsPadding，
 * 在主窗口内。背景与顶栏普通 animateEnterExit 125ms 淡变，不进共享
 * 边界、与 250ms 形变解耦；共享图在 overlay 中盖在背景之上、顶栏
 * 之下（层级 page < mini-bar < GalleryHost，顶栏在壳内最后组合）。
 * 返回键由内容自己接（Nav3Back），壳只管关闭按钮。
 */
@Composable
private fun AnimatedVisibilityScope.FullscreenOverlayShell(
    title: String,
    onClose: () -> Unit,
    contentModifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.animateEnterExit(
                enter = GalleryShellEnterTransition,
                exit = GalleryShellExitTransition,
                label = "galleryShellBackground",
            ).fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                // 吞掉点按：形变中根容器还小，背景外点按不落到详情源端
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        )
        Box(contentModifier.fillMaxSize()) {
            content()
        }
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

/** 双击目标倍数：适配大小（scale=1）的 2.5 倍，点哪放大哪。 */
internal const val DOUBLE_TAP_ZOOM_FACTOR = 2.5f

/** 捏合最大倍数：适配大小的 5 倍。 */
internal const val MAX_ZOOM_FACTOR = 5f

/** 已放大到双击目标或以上时双击还原，否则放大到目标。 */
internal fun doubleTapShouldReset(currentScale: Float): Boolean =
    currentScale.isFinite() && currentScale >= DOUBLE_TAP_ZOOM_FACTOR - 0.05f

/**
 * Telephoto 变换换算到唯一图片节点的 graphicsLayer：Telephoto offset
 * 以全屏视口原点为基准（点映射 x' = scale*x + offset），图片节点原点
 * 在 fitted 左上 fittedTopLeft、transformOrigin=左上，节点内点 q 的
 * 屏幕位置为 fittedTopLeft + scale*q + translation。两式相等得
 * translation = offset + fittedTopLeft*(scale-1)。静止 scale=1、
 * offset=0 时恒等。纯逻辑，可测。
 */
internal fun galleryZoomTranslation(
    offset: Offset,
    fittedTopLeft: Offset,
    scale: Float,
): Offset {
    val s = if (scale.isFinite()) scale else 1f
    return offset + fittedTopLeft * (s - 1f)
}

/**
 * 关闭统一进度：progress 为形变进度（1=查看器稳态，0=源落点，已按
 * 形变曲线缓动）。同一节点的倍数收到 1、平移收到 0，落帧即源矩形
 * Crop 缩略图。纯逻辑，可测。
 */
internal fun galleryCloseScale(scale: Float, progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    val s = if (scale.isFinite()) scale else 1f
    return 1f + (s - 1f) * p
}

internal fun galleryCloseOffset(offset: Offset, progress: Float): Offset {
    val p = progress.coerceIn(0f, 1f)
    return if (p == 0f) Offset.Zero else offset * p
}

/** 是否已变换：放大/缩小橡皮筋/平移过才需要放开裁剪。 */
internal fun galleryZoomIsTransformed(scale: Float, offset: Offset): Boolean =
    scale.isFinite() && offset.x.isFinite() && offset.y.isFinite() &&
        (kotlin.math.abs(scale - 1f) > 0.01f ||
            kotlin.math.abs(offset.x) > 1f || kotlin.math.abs(offset.y) > 1f)

/**
 * 子采样倍数换算：rememberSubSamplingImageState 把 contentLocation
 * 覆盖为原图 unscaled，initialScale=fitted/原图（大图 <1、小图 >1）。
 * ZoomSpec.maximum 相对 unscaled 原图、zoomTo 的 factor 是 finalZoom，
 * 两者都要乘 initialScale 才是「适配大小的倍数」：捏合上限
 * 5*initialScale、双击目标 2.5*initialScale，userZoom 上限恒 5。
 * 普通图路径 initialScale=1，公式退化为原值。纯逻辑，可测。
 */
internal fun galleryMaxZoomFactor(initialScale: Float): Float =
    MAX_ZOOM_FACTOR * initialScale

internal fun galleryDoubleTapFinalZoom(initialScale: Float): Float =
    DOUBLE_TAP_ZOOM_FACTOR * initialScale

/** 子采样关闭目标 userZoom：形变进度把倍数收到 1（完整显示）。 */
internal fun galleryCloseTargetUserZoom(snapshotUserZoom: Float, progress: Float): Float =
    galleryCloseScale(snapshotUserZoom, progress)

/**
 * 子采样关闭目标 offset：静止完整显示时 offset=fittedTopLeft（原图
 * 坐标映射到 fitted 矩形），快照 offset 随进度线性收到 fittedTopLeft。
 */
internal fun galleryCloseTargetOffset(
    snapshotOffset: Offset,
    fittedTopLeft: Offset,
    progress: Float,
): Offset {
    val p = progress.coerceIn(0f, 1f)
    return snapshotOffset * p + fittedTopLeft * (1f - p)
}

/**
 * zoomTo 绕 centroid 缩放时 offset 的变换：offset' = c - r*(c-offset)，
 * r=目标/当前 userZoom。反解使 offset 恰落 targetOffset 的 centroid。
 * r=1 时无解（靠 panBy），返回 targetOffset 占位。纯逻辑，可测。
 */
internal fun galleryZoomCentroidForTargetOffset(
    currentOffset: Offset,
    targetOffset: Offset,
    zoomRatio: Float,
): Offset {
    if (!zoomRatio.isFinite() || abs(zoomRatio - 1f) < 0.0001f) return targetOffset
    return (targetOffset - currentOffset * zoomRatio) / (1f - zoomRatio)
}

/** 关闭快照：userZoom/offset/initialScale 与渲染路径，形变进度驱动。 */
internal data class GalleryCloseSnapshot(
    val userZoom: Float,
    val offset: Offset,
    val initialScale: Float,
    val subSampling: Boolean,
)

/** 已解析的子采样源与解码选项（preview 在 source 内）。 */
internal class GallerySubSamplingSource(
    val source: SubSamplingImageSource,
    val imageOptions: ImageBitmapOptions,
)

/**
 * Coil 胶水（复刻 Telephoto coil3 Coil3ImageSource 语义）：execute
 * 强制写磁盘，成功且 BitmapImage 时 diskCache snapshot 建 file
 * source（preview=已解码 bitmap，onClose 关 snapshot）；无 disk key
 * 且来自 disk/memory 时映射 Uri 走 contentUriOrNull（本地图）；
 * 格式嗅探排除 SVG/GIF/AVIF/vector。源不可用时重试一次逼落盘，
 * 仍不可用返回 null 退回普通图。source 身份稳定，dispose 关闭
 * 后不复用。
 */
private suspend fun resolveGallerySubSamplingSource(
    context: Context,
    imageLoader: ImageLoader,
    url: String,
    decodeSize: IntSize,
): GallerySubSamplingSource? {
    for (retry in 0..1) {
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(decodeSize.width, decodeSize.height)
            .memoryCacheKey(url)
            .placeholderMemoryCacheKey(url)
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(
                if (retry > 0) CachePolicy.WRITE_ONLY else CachePolicy.ENABLED,
            )
            .precision(Precision.INEXACT)
            .maxBitmapSize(coil3.size.Size.ORIGINAL)
            .crossfade(false)
            .build()
        val result = imageLoader.execute(request)
        val bitmap = (result as? SuccessResult)?.image as? BitmapImage
        if (result !is SuccessResult || bitmap == null) return null
        val preview = bitmap.bitmap.asImageBitmap()
        val source = when {
            result.diskCacheKey != null -> {
                val snapshot = withContext(Dispatchers.IO) {
                    imageLoader.diskCache?.openSnapshot(result.diskCacheKey!!)
                }
                snapshot?.let {
                    SubSamplingImageSource.file(
                        it.data, preview, onClose = it::close,
                    )
                }
            }
            result.dataSource == DataSource.DISK ||
                result.dataSource == DataSource.MEMORY_CACHE -> {
                val uri = when (val mapped = imageLoader.components.map(
                    url, Options(context),
                )) {
                    is Uri -> mapped
                    is File -> Uri.parse(mapped.path)
                    is CoilUri -> mapped.toAndroidUri()
                    else -> null
                }
                uri?.let { SubSamplingImageSource.contentUriOrNull(it, preview) }
                    ?.takeIf {
                        result.dataSource != DataSource.MEMORY_CACHE ||
                            it.exists(context)
                    }
            }
            else -> null
        }
        if (source != null && source.canBeSubSampled(context)) {
            return GallerySubSamplingSource(
                source, ImageBitmapOptions(from = bitmap.bitmap),
            )
        }
        source?.close()
        // 源不可用（内存命中但磁盘被清等）：重试一次逼重新落盘
    }
    return null
}

/**
 * 查看器内容报告尺寸恒为 fitted，与测量约束无关。scaleToBounds
 * 在转场首帧用目标（源方形格）约束 lookahead 重测内容：若内容
 * 跟着约束报告方形，放大画面会先被裁成方形再缩放（v2.0.923
 * 真机）。锁定 fitted 后稳定布局不变，bounds 形变只做图形缩放，
 * 放大溢出随 bounds 同步收回。纯逻辑，可测。
 */
internal fun galleryViewerContentSize(
    fittedSize: IntSize,
    lookaheadMaxSize: IntSize,
): IntSize = fittedSize

/**
 * 自定义 layout 原型：外层报告 fitted 尺寸（sharedBounds 边界），
 * 内层按全屏 viewport 测量、偏移 -fittedTopLeft 放置，使
 * SubSamplingImage 的 onSizeChanged 拿到全屏、tile 按全屏判断，
 * 放大溢出留白区 tile 齐全。溢出裁剪由外层 sharedBounds 的
 * clipEnabled 控制（未放大裁到 fitted 圆角，放大放开）。
 * 报告尺寸锁定 fitted，不随 lookahead 目标约束变（见上）。
 */
private fun Modifier.galleryFullViewportLayout(
    viewportSize: IntSize,
    fittedSize: IntSize,
    fittedTopLeft: Offset,
): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(
        Constraints.fixed(viewportSize.width, viewportSize.height),
    )
    val reported = galleryViewerContentSize(
        fittedSize,
        IntSize(constraints.maxWidth, constraints.maxHeight),
    )
    layout(reported.width, reported.height) {
        placeable.place(
            IntOffset(
                -fittedTopLeft.x.roundToInt(),
                -fittedTopLeft.y.roundToInt(),
            ),
        )
    }
}

/**
 * 作品里的插图：一排可横向滚动的缩略图，点一张进入单图全屏查看。
 * LazyRow 懒加载（张数无界只组合可见项）；点开的那张本就已组合，
 * 外层槽位尺寸保留，关闭缩回原位。查看器打开期间整条源端隐藏。
 */
@Composable
internal fun ImageStrip(
    urls: List<String>,
    thumbSize: Dp = 104.dp,
    viewerOpen: Boolean = false,
    sharedOwner: String? = null,
    onOpen: (Int, Float?) -> Unit,
) {
    val listState = rememberLazyListState()
    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(urls, key = { index, url -> "$index:$url" }, contentType = { _, _ -> "image" }) { index, url ->
            // 源端加载成功即记下图片比例，打开时传给查看器定 fitted 矩形
            var aspectRatio by remember(url) { mutableStateOf<Float?>(null) }
            Box(Modifier.size(thumbSize)) {
                AnimatedVisibility(
                    visible = !viewerOpen,
                    enter = GalleryEnterTransition,
                    exit = GalleryExitTransition,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(
                        Modifier.fillMaxSize()
                            .gallerySharedBounds(sharedOwner, index, this@AnimatedVisibility, restCorner = 12.dp, counterpartCorner = 0.dp)
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .clickable { onOpen(index, aspectRatio) },
                    ) {
                        // 缓存键与查看器同为 url（官方异步图共享要求）：查看器
                        // placeholder 直接命中已解码缩略图，转场不闪空白
                        RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, decodePx = 360, cacheKey = url, description = stringResource(R.string.gallery_image_strip_1, index + 1), onAspectRatio = { aspectRatio = it })
                    }
                }
            }
        }
    }
}

/**
 * 全屏看图内容，单图形态：点哪张开哪张，完整显示整图，关闭缩回原位。
 * 无 Pager 翻页。共享目标是居中的 fitted 矩形，落地即完整显示，
 * 矩形外是壳层 surface 背景。比例未知（源图未加载完）时整场走全屏
 * Fit 兜底，不中途切换几何，避免跳变。
 *
 * 一张图承担形变与缩放：全屏 Box 挂 Telephoto Modifier.zoomable
 * （autoApplyTransformations=false）只收手势不画图，viewport=全屏，
 * 留白区双击/捏合/平移都响应、钳制对齐屏幕边；内层唯一图片节点
 * 挂 fitted sharedBounds，自己把 contentTransformation 应用到同一
 * graphicsLayer。形变期手势禁用，落地启用双击 2.5 倍点哪放大哪/
 * 再双击还原完整显示、捏合中心上限 5 倍、拖动惯性、越界橡皮筋
 * （Telephoto 手势本体）。放大关闭不先还原：关闭瞬间快照倍数/平移，
 * 同一节点随形变进度直接缩回源缩略图，不经完整显示。首次放大时
 * 同一节点换 2 倍线性解码框（无真子采样，见文件头对照）。
 * 本函数只在宿主 AnimatedContent 的查看器端组合，scope 即其
 * AnimatedVisibilityScope；退出内容由 AnimatedContent 保留到转场结束。
 */
@Composable
private fun AnimatedVisibilityScope.ImageViewerContent(
    host: GalleryHostState,
    viewer: GalleryViewerState,
) {
    val scope = this
    val shared = LocalSharedScope.current
    val density = LocalDensity.current
    // 退出途中本内容仍组合，但返回键只认当前目标状态，避免重复关闭
    val isTarget = host.viewer == viewer
    // Telephoto 变换状态：key 按打开会话隔离，rememberSaveable 不把
    // 上次放大状态恢复到重开。固定 ZoomSpec：双击/捏合倍数以适配
    // 大小为基准（baseZoom=1），不随初始倍数漂移。
    val zoomState = key(viewer.owner, viewer.index, viewer.url) {
        rememberZoomableState(
            // maximum 相对 unscaled：普通图 unscaled=fitted、子采样
            // unscaled=原图，统一按 initialScale 换算，userZoom 上限恒 5
            zoomSpec = DynamicZoomSpec { inputs ->
                val initialScale = inputs.scaledContentBounds.size.maxDimension /
                    inputs.unscaledContentSize.maxDimension
                ZoomSpec(
                    maxZoomFactor = galleryMaxZoomFactor(
                        if (initialScale.isFinite() && initialScale > 0f) {
                            initialScale
                        } else {
                            1f
                        },
                    ),
                    minZoomFactor = 1f,
                    overzoomEffect = OverzoomEffect.RubberBanding,
                )
            },
            autoApplyTransformations = false,
            hardwareShortcutsSpec = HardwareShortcutsSpec.Disabled,
        )
    }
    // 形变落地才启用手势；关闭流程开始后锁住，避免形变被手势干扰
    var gesturesReady by remember(viewer) { mutableStateOf(false) }
    var closing by remember(viewer) { mutableStateOf(false) }
    // 放大直接关闭快照：非空时同一节点按快照变换随形变进度收回，
    // 冻结 fling/settle 漂移，位置连续、速度切到形变路径
    var closeSnapshot by remember(viewer) {
        mutableStateOf<GalleryCloseSnapshot?>(null)
    }
    // 子采样源：异步解析，就绪且未放大时切换渲染（见文件头）
    val context = LocalContext.current
    val imageLoader = remember(context) { context.imageLoader }
    var subSampling by remember(viewer) {
        mutableStateOf<GallerySubSamplingSource?>(null)
    }
    var subSamplingActive by remember(viewer) { mutableStateOf(false) }
    val currentSubSampling by rememberUpdatedState(subSampling)
    val currentSubSamplingActive by rememberUpdatedState(subSamplingActive)
    DisposableEffect(viewer) {
        onDispose {
            // 未交接给 rememberSubSamplingImageState 的源手动关
            // （snapshot 锁）；已交接的由它 dispose 关闭，不重复关
            if (!currentSubSamplingActive) currentSubSampling?.source?.close()
        }
    }
    // 首次放大换高清解码框（同一节点、placeholder 垫底、几何不动）
    var hiRes by remember(viewer) { mutableStateOf(false) }
    // 形变统一进度（1=稳态，0=源落点），与 boundsTransform 同规格，
    // 关闭的倍数/平移都由它驱动，同步不跳变
    val morphProgress = scope.transition.animateFloat(
        transitionSpec = {
            tween(GALLERY_MORPH_MS, easing = GalleryMorphEasing)
        },
        label = "galleryCloseProgress",
    ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
    LaunchedEffect(viewer, shared, isTarget) {
        if (shared == null) {
            if (host.viewer == viewer && !closing) gesturesReady = true
        } else {
            // 等共享转场真正开始再等它结束（isTransitionActive 要目标
            // 组合后一两帧才 true）；600ms 兜底，形变本身 250ms。
            val startedAt = withFrameMillis { it }
            var sawActive = false
            while (true) {
                val now = withFrameMillis { it }
                if (shared.isTransitionActive) sawActive = true
                if (sawActive && !shared.isTransitionActive) break
                if (now - startedAt >= 600L) break
            }
            if (host.viewer == viewer && !closing) gesturesReady = true
        }
    }
    // 关闭途中重开（无串行门，官方 Transition 中途改向）：退出内容
    // 被复用时清掉关闭锁与快照，变换回到 live 值随进度反向
    LaunchedEffect(isTarget) {
        if (isTarget && closing) {
            // 关闭途中重开：保留快照，变换随进度反向回快照值，
            // 落地（progress=1）才清快照启用手势，避免跳变
            closing = false
            gesturesReady = false
        }
    }
    LaunchedEffect(isTarget, closeSnapshot) {
        if (isTarget && closeSnapshot != null) {
            snapshotFlow { morphProgress.value }.collect { progress ->
                if (progress >= 0.999f) {
                    closeSnapshot = null
                    gesturesReady = true
                }
            }
        }
    }
    LaunchedEffect(zoomState) {
        snapshotFlow { zoomState.contentTransformation.scaleMetadata.userZoom }
            .collect { if (it > 1.01f && !subSamplingActive) hiRes = true }
    }
    fun requestClose() {
        if (closing) return
        closing = true
        gesturesReady = false
        // 快照当前变换：同一节点随形变进度直接缩回源缩略图，
        // 不先还原、不等待；未放大时快照恒等，照常形变
        if (closeSnapshot == null) {
            val transformation = zoomState.contentTransformation
            closeSnapshot = if (transformation.isSpecified) {
                GalleryCloseSnapshot(
                    userZoom = transformation.scaleMetadata.userZoom,
                    offset = transformation.offset,
                    initialScale = maxOf(transformation.scaleMetadata.initialScale.scaleX, transformation.scaleMetadata.initialScale.scaleY),
                    subSampling = subSamplingActive,
                )
            } else {
                GalleryCloseSnapshot(1f, Offset.Zero, 1f, subSamplingActive)
            }
        }
        host.closeViewer()
    }
    Nav3Back(enabled = isTarget) { requestClose() }
    // 几何整场锁定：比例已知走 fitted 矩形，未知走全屏 Fit，
    // 加载完成不切换，避免目标边界中途跳变
    val aspectRatio = remember(viewer) { viewer.aspectRatio }
    val decodeSize = rememberLargeImageDecodeSize()
    // 子采样源解析：整场只解析一次（decodeSize 取打开时值，旋转不重解）
    val initialDecodeSize = remember(viewer) { decodeSize }
    LaunchedEffect(viewer) {
        subSampling = resolveGallerySubSamplingSource(
            context, imageLoader, viewer.url, initialDecodeSize,
        )
    }
    // 切换条件：源就绪、形变落地、未放大、未关闭；放大中就绪等还原
    val userZoomAtRest by remember(zoomState) {
        derivedStateOf {
            abs(zoomState.contentTransformation.scaleMetadata.userZoom - 1f) <= 0.01f
        }
    }
    LaunchedEffect(subSampling, gesturesReady, userZoomAtRest, closing) {
        if (subSampling != null && gesturesReady && userZoomAtRest && !closing &&
            closeSnapshot == null
        ) {
            subSamplingActive = true
        }
    }
    FullscreenOverlayShell(
        title = "${viewer.index + 1} / ${viewer.total}",
        onClose = ::requestClose,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val (fittedWidth, fittedHeight) = galleryFittedSize(
                maxWidth.value,
                maxHeight.value,
                aspectRatio,
            )
            val fittedWidthPx = with(density) { fittedWidth.dp.toPx() }
            val fittedHeightPx = with(density) { fittedHeight.dp.toPx() }
            val viewportWidthPx = with(density) { maxWidth.toPx() }
            val viewportHeightPx = with(density) { maxHeight.toPx() }
            val fittedTopLeft = Offset(
                (viewportWidthPx - fittedWidthPx) / 2f,
                (viewportHeightPx - fittedHeightPx) / 2f,
            )
            // 普通图内容位置=fitted 矩形（baseZoom=1）；子采样激活后
            // rememberSubSamplingImageState 覆盖为原图 unscaled，不再写
            LaunchedEffect(zoomState, fittedWidthPx, fittedHeightPx, subSamplingActive) {
                if (!subSamplingActive) {
                    zoomState.setContentLocation(
                        ZoomableContentLocation.scaledInsideAndCenterAligned(
                            Size(fittedWidthPx, fittedHeightPx),
                        ),
                    )
                }
            }
            // 子采样放大关闭驱动：按形变进度 snap 驱动 zoomState 本身，
            // tile 选区随变换更新；重开时进度反向，变换回快照值
            LaunchedEffect(closeSnapshot, subSamplingActive, fittedTopLeft) {
                val snapshot = closeSnapshot
                if (snapshot != null && snapshot.subSampling && subSamplingActive) {
                    snapshotFlow { morphProgress.value }.collect { progress ->
                        val targetUserZoom = galleryCloseTargetUserZoom(
                            snapshot.userZoom, progress,
                        )
                        val targetOffset = galleryCloseTargetOffset(
                            snapshot.offset, fittedTopLeft, progress,
                        )
                        val current = zoomState.contentTransformation
                        if (current.isSpecified) {
                            val currentUserZoom =
                                current.scaleMetadata.userZoom
                            if (abs(targetUserZoom - currentUserZoom) > 0.0001f) {
                                zoomState.zoomTo(
                                    zoomFactor = snapshot.initialScale *
                                        targetUserZoom,
                                    centroid = galleryZoomCentroidForTargetOffset(
                                        current.offset,
                                        targetOffset,
                                        targetUserZoom / currentUserZoom,
                                    ),
                                    animationSpec = SnapSpec(),
                                )
                            }
                            val after = zoomState.contentTransformation
                            if (after.isSpecified) {
                                val delta = targetOffset - after.offset
                                if (abs(delta.x) > 0.5f || abs(delta.y) > 0.5f) {
                                    zoomState.panBy(delta, SnapSpec())
                                }
                            }
                        }
                    }
                }
            }
            val gesturesEnabled = gesturesReady && !closing && isTarget &&
                closeSnapshot == null
            // 全屏手势面：只收手势不画图；形变期 gestures=None 且
            // 双击监听置 null，触摸落到背景吞掉，不穿透到详情源端
            Box(
                Modifier.fillMaxSize().zoomable(
                    state = zoomState,
                    gestures = if (gesturesEnabled) {
                        EnabledZoomGestures.ZoomAndPan
                    } else {
                        EnabledZoomGestures.None
                    },
                    onDoubleClick = if (gesturesEnabled) {
                        DoubleClickToZoomListener { state, centroid ->
                            val userZoom =
                                state.contentTransformation.scaleMetadata.userZoom
                            if (doubleTapShouldReset(userZoom)) {
                                state.resetZoom()
                            } else {
                                state.zoomTo(
                                    zoomFactor = galleryDoubleTapFinalZoom(
                                        state.contentTransformation
                                            .scaleMetadata.initialScale.scaleX,
                                    ),
                                    centroid = centroid,
                                )
                            }
                        }
                    } else {
                        null
                    },
                    clipToBounds = false,
                ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(fittedWidth.dp, fittedHeight.dp)
                        .gallerySharedBounds(
                            viewer.owner,
                            viewer.index,
                            scope,
                            // fitted 矩形四角与背景相接，静止圆角 0dp，
                            // 与源端圆角成对插值不变
                            restCorner = 0.dp,
                            counterpartCorner = viewer.sourceCorner,
                            preMorphCorner = viewer.sourceCorner,
                            overlayZIndex = 1f,
                            clipEnabled = {
                                val snapshot = closeSnapshot
                                val effectiveUserZoom = if (snapshot != null) {
                                    galleryCloseScale(
                                        snapshot.userZoom, morphProgress.value,
                                    )
                                } else {
                                    zoomState.contentTransformation
                                        .scaleMetadata.userZoom
                                }
                                abs(effectiveUserZoom - 1f) <= 0.01f
                            },
                        ),
                ) {
                    // 唯一一张图：子采样就绪后内层全屏测量偏移放置，
                    // tile 按全屏判断；未就绪/退回路径普通图同缓存键
                    // 首帧命中源端已解码图，内部变换即缩放本身。
                    val activeSubSampling = subSampling?.takeIf { subSamplingActive }
                    if (activeSubSampling != null) {
                        Box(
                            Modifier.requiredSize(
                                fittedWidth.dp, fittedHeight.dp,
                            ).galleryFullViewportLayout(
                                viewportSize = IntSize(
                                    viewportWidthPx.roundToInt(),
                                    viewportHeightPx.roundToInt(),
                                ),
                                fittedSize = IntSize(
                                    fittedWidthPx.roundToInt(),
                                    fittedHeightPx.roundToInt(),
                                ),
                                fittedTopLeft = fittedTopLeft,
                            ),
                        ) {
                            SubSamplingImage(
                                state = rememberSubSamplingImageState(
                                    imageSource = activeSubSampling.source,
                                    zoomableState = zoomState,
                                    imageOptions = activeSubSampling.imageOptions,
                                ),
                                contentDescription = stringResource(
                                    R.string.gallery_max_y_1,
                                ),
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    } else {
                        RemoteImage(
                            viewer.url,
                            Modifier.requiredSize(
                                fittedWidth.dp, fittedHeight.dp,
                            ).graphicsLayer {
                                transformOrigin = TransformOrigin(0f, 0f)
                                val progress = morphProgress.value
                                val snapshot = closeSnapshot
                                if (snapshot != null && !snapshot.subSampling) {
                                    val scale = galleryCloseScale(
                                        snapshot.userZoom, progress,
                                    )
                                    val translation = galleryCloseOffset(
                                        galleryZoomTranslation(
                                            snapshot.offset,
                                            fittedTopLeft,
                                            snapshot.userZoom,
                                        ),
                                        progress,
                                    )
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = translation.x
                                    translationY = translation.y
                                } else {
                                    // 未指定（初始化中）按恒等画，形变首帧不空白
                                    val t = zoomState.contentTransformation
                                    val liveScale = if (t.isSpecified) {
                                        t.scaleMetadata.userZoom
                                    } else {
                                        1f
                                    }
                                    val liveOffset = if (t.isSpecified) {
                                        t.offset
                                    } else {
                                        Offset.Zero
                                    }
                                    val scale = galleryCloseScale(liveScale, progress)
                                    val translation = galleryCloseOffset(
                                        galleryZoomTranslation(
                                            liveOffset, fittedTopLeft, liveScale,
                                        ),
                                        progress,
                                    )
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = translation.x
                                    translationY = translation.y
                                }
                            },
                            contentScale = if (aspectRatio != null) {
                                ContentScale.Crop
                            } else {
                                ContentScale.Fit
                            },
                            crossfade = false,
                            cacheKey = if (hiRes) "${viewer.url}#zoom" else viewer.url,
                            placeholderKey = viewer.url,
                            decodeSize = if (hiRes) {
                                IntSize(decodeSize.width * 2, decodeSize.height * 2)
                            } else {
                                decodeSize
                            },
                            description = stringResource(R.string.gallery_max_y_1),
                        )
                    }
                }
            }
        }
    }
}

/** 图片分组显示的阈值：总数不超过它时保持一排横滑，超过才按文件夹分组进网格。 */
internal const val IMAGE_STRIP_LIMIT = 24

/**
 * 分组网格内容：宿主 AnimatedContent 的网格端。网格内点开查看器，
 * 源端读宿主同一查看器状态同帧隐藏，关闭缩回网格当前张；
 * 查看器打开期间网格返回键停用，先关查看器再关网格。
 */
@Composable
private fun AnimatedVisibilityScope.GalleryGridContent(
    host: GalleryHostState,
    grid: GalleryGridState,
) {
    val group = grid.group
    val gridState = rememberLazyGridState()
    val viewerOpen = host.isViewerOpen(grid.owner)
    Nav3Back(enabled = host.grid == grid && !viewerOpen) { host.closeGrid() }
    val overlayScope = this
    FullscreenOverlayShell(
        title = "${group.label.text()} · ${group.urls.size}",
        onClose = { host.closeGrid() },
    ) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(3),
            // 网格内容随壳层线性淡变；查看器打开期间整网格源端隐藏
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
                var aspectRatio by remember(url) { mutableStateOf<Float?>(null) }
                Box(Modifier.aspectRatio(1f)) {
                    AnimatedVisibility(
                        visible = !viewerOpen,
                        enter = GalleryEnterTransition,
                        exit = GalleryExitTransition,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Box(
                            Modifier.fillMaxSize()
                                .gallerySharedBounds(grid.owner, index, this@AnimatedVisibility, restCorner = 8.dp, counterpartCorner = 0.dp)
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                .clickable {
                                    if (host.viewer == null) {
                                        host.openViewer(
                                            GalleryViewerState(
                                                owner = grid.owner,
                                                index = index,
                                                url = url,
                                                total = group.urls.size,
                                                sourceCorner = 8.dp,
                                                aspectRatio = aspectRatio,
                                            ),
                                        )
                                    }
                                },
                        ) {
                            RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, decodePx = 360, cacheKey = url, description = stringResource(R.string.gallery_image_strip_1, index + 1), onAspectRatio = { aspectRatio = it })
                        }
                    }
                }
            }
        }
    }
}

/**
 * 插画区内容：图片少时一排横滑（与旧版一致）；多时按文件夹分组，
 * 每组一行入口（缩略图预览 + 组名 + 张数），点进三列网格，单图查看。
 * 打开只同步写宿主单状态，查看器/网格由 AppRoot 宿主 AnimatedContent
 * 渲染，源端与查看器端同帧翻转。
 */
@Composable
internal fun ImageGroupsSection(groups: List<FileTree.ImageGroup>, thumbSize: Dp = 104.dp) {
    val total = groups.sumOf { it.urls.size }
    // 本入口实例的共享 owner：同屏多组/多详情不串键
    val sharedOwner = remember { "gallery-" + java.util.UUID.randomUUID().toString() }
    val host = LocalGalleryHost.current
    if (total <= IMAGE_STRIP_LIMIT) {
        val urls = groups.flatMap { it.urls }
        ImageStrip(
            urls,
            thumbSize,
            viewerOpen = host?.isViewerOpen(sharedOwner) == true,
            sharedOwner = sharedOwner,
        ) { index, aspectRatio ->
            if (host != null && host.viewer == null) {
                host.openViewer(
                    GalleryViewerState(
                        owner = sharedOwner,
                        index = index,
                        url = urls[index],
                        total = urls.size,
                        sourceCorner = 12.dp,
                        aspectRatio = aspectRatio,
                    ),
                )
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            groups.forEach { group ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable {
                            host?.openGrid(GalleryGridState(sharedOwner, group))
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
}
