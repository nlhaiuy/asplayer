package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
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
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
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
 * 图片查看器共享元素转场：nilbooru compare-4/5 官方 hero 接法
 * （2026-12-28 林原令按此重做，删缩放/淡入淡出等附加动画）。
 * 同一张图两端 sharedElement 只渲染目标一份，不用 sharedBounds
 * 容器形变（两份同时渲染靠交叉淡化衔接，是两段式叠层根源）；
 * 两端 ContentScale.Crop（查看器节点=fitted 矩形、宽高比=图片
 * 宽高比，Crop 与 Fit 静止等价；详情封面源端 Fit 是既有观感，
 * 高图完整显示，不改）；尺寸类修饰符在 sharedElement 左边、共享
 * clip 在右边（查看器端无 clip，放大内容溢出 fitted 矩形铺满
 * 全屏）；形变一段动画，壳背景/顶栏/网格/迷你栏不叠淡变。
 * 圆角不插值、ContentScale 不动画为官方限制，目标端圆角生效。
 * 放大关闭：sharedElement 只渲染源缩略图一份形变缩回，无复位
 * 停顿、无关闭进度驱动缩放。数值：形变 250ms（林原定），双击
 * 适配大小 2.5 倍点哪放大哪、再双击还原，捏合上限 5 倍。
 *
 * 缩放/子采样：全屏手势面挂 Telephoto Modifier.zoomable 只收
 * 手势，唯一图片节点 fitted 尺寸自己应用 contentTransformation
 * 到 graphicsLayer（autoApply=false）；SubSamplingImage 独立组件
 * viewport 只认自身尺寸，自定义 layout 按全屏测量、偏移
 * -fittedTopLeft 放置使 tile 按全屏判可见，与手势面共用
 * ZoomableState。子采样源就绪、形变落地、未放大时才切换渲染。
 * Coil 胶水：execute 后 diskCache snapshot 建 file source，
 * SVG/GIF/AVIF/vector 退回普通图（首次放大换 2 倍解码框）。
 *
 * 翻页：HorizontalPager（beyondViewportPageCount=1），共享节点
 * 只挂 settledPage，翻页落定后移交新当前页，相邻页不误飞行；
 * 关闭只在 settled 发生，翻页中途关闭先落定再关。手势仲裁靠
 * Telephoto nested scroll。后台跟随：宿主持 viewerIndex，
 * 插画条/网格完整可见不滚、否则居中；无高亮。详情封面单张
 * 不翻页。
 */

/** 共享键：owner 区分入口实例（封面/插画条/分组），index 是组内下标。 */
internal data class GallerySharedKey(val owner: String, val index: Int)

internal fun gallerySharedKey(owner: String, index: Int) = GallerySharedKey(owner, index)

// 时长（林原定）：形变开/关统一 250ms，emphasized 曲线
// CubicBezier(0.2,0,0,1)。无淡入淡出等附加动画。
internal const val GALLERY_MORPH_MS = 250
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

/** 方形格子实际像素边长：格子 dp 按 density 换算，向上取整。纯逻辑，可测。 */
internal fun galleryCellPx(cellDp: Float, density: Float): Int {
    if (cellDp <= 0f || density <= 0f || !cellDp.isFinite() || !density.isFinite()) {
        return 1
    }
    return ceil(cellDp * density).toInt().coerceAtLeast(1)
}

/** 方形缩略图解码边长：格子实际像素的 2 倍超采样。927 按格子像素
 * 精确解码无余量，大图直缩到格子尺寸细线（头发/眼镜）走样出锯齿；
 * 2 倍解码后绘制缩小一半，Medium 过滤的 mipmap 生效平滑。纯逻辑，可测。 */
internal fun galleryThumbDecodePx(cellDp: Float, density: Float): Int =
    galleryCellPx(cellDp, density) * 2

/** 三列网格格宽 dp：全屏宽减左右 padding 8+8 与列间距 8*2。 */
internal fun galleryGridCellDp(screenWidthDp: Float): Float =
    ((screenWidthDp - 32f) / 3f).coerceAtLeast(1f)

/** 后台跟随：目标项在视口内完整可见则不滚（林原定）。offset/size
 * 与 viewport 起止同坐标系（LazyList layoutInfo）。纯逻辑，可测。 */
internal fun galleryItemFullyVisible(
    itemOffset: Int,
    itemSize: Int,
    viewportStart: Int,
    viewportEnd: Int,
): Boolean = itemOffset >= viewportStart &&
    itemOffset + itemSize <= viewportEnd

/** animateScrollToItem 居中 scrollOffset：正值把项推过视口起点，
 * 居中需负值 -(视口-项)/2。纯逻辑，可测。 */
internal fun galleryCenterScrollOffset(viewportPx: Int, itemPx: Int): Int =
    -((viewportPx - itemPx).coerceAtLeast(0) / 2)

/** 翻页索引钳制：空列表回 0。纯逻辑，可测。 */
internal fun galleryClampPage(index: Int, total: Int): Int =
    if (total <= 0) 0 else index.coerceIn(0, total - 1)

/**
 * 源端与查看器 AnimatedVisibility 进出均为 None（ImageMorph/ProfileGallery
 * 同形态）：共享边界自己承担运动，淡变/滑动会让共享图脱离槽位。
 * 源槽尺寸由外层 Box/封面高度保留，返回落点不塌陷。
 */
internal val GalleryEnterTransition: EnterTransition = EnterTransition.None
internal val GalleryExitTransition: ExitTransition = ExitTransition.None

/** 源端/查看器共用 sharedElement（官方 hero）：只渲染目标一份，
 * 形变 250ms；[corner] 非空时 clip 在 sharedElement 右边（源端
 * 圆角），查看器端传 null 不裁剪、放大溢出 fitted 矩形。
 * 调用方尺寸类修饰符须在本修饰符左边。无共享作用域时只剩 clip。 */
@Composable
internal fun Modifier.gallerySharedElement(
    owner: String?,
    index: Int,
    scope: AnimatedVisibilityScope,
    corner: Dp?,
): Modifier {
    val shared = LocalSharedScope.current
    val clipped = if (corner != null) clip(RoundedCornerShape(corner)) else this
    if (shared == null || owner == null) return clipped
    val base = this
    return with(shared) {
        val element = base.sharedElement(
            sharedContentState = rememberSharedContentState(
                key = gallerySharedKey(owner, index),
            ),
            animatedVisibilityScope = scope,
            boundsTransform = GalleryBoundsTransform,
            placeholderSize =
                androidx.compose.animation.SharedTransitionScope.PlaceholderSize.AnimatedSize,
        )
        if (corner != null) element.clip(RoundedCornerShape(corner)) else element
    }
}

/** 查看器单状态：打开时整包写入，关闭写 null；AnimatedContent 退出内容
 * 保留本对象到共享转场结束，不需要 onExited 清数据。 */
internal data class GalleryViewerState(
    val owner: String,
    /** 打开时的初始页；翻页后当前页由宿主 viewerIndex 跟随。 */
    val index: Int,
    /** 同组全部图片（左右滑动序列）；封面只有自己一张不翻页。 */
    val urls: List<String>,
    /** 初始页源端已加载图片的宽高比；未知为 null 走全屏 Fit 兜底，
     * 其余页比例读宿主 aspectRatios 或本页加载后补。 */
    val aspectRatio: Float? = null,
) {
    val url: String get() = urls[galleryClampPage(index, urls.size)]
    val total: Int get() = urls.size
}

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

    /** 各源格已加载图片比例：翻页后新当前页定 fitted 矩形用，
     * 源端/查看器页加载成功即写。 */
    val aspectRatios = mutableStateMapOf<GallerySharedKey, Float>()

    /** 查看器当前页（settled）：后台插画条/网格跟随滚动读它。 */
    var viewerIndex by mutableStateOf<Int?>(null)
        private set

    fun openViewer(state: GalleryViewerState) {
        viewerIndex = galleryClampPage(state.index, state.urls.size)
        viewer = state
    }

    fun updateViewerIndex(index: Int) {
        val current = viewer ?: return
        viewerIndex = galleryClampPage(index, current.urls.size)
    }

    fun closeViewer() {
        viewer = null
        viewerIndex = null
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
 * 在主窗口内。背景与顶栏无动画直接显隐，不叠淡变；共享图在 overlay
 * 中盖在背景之上、顶栏之下（层级 page < mini-bar < GalleryHost）。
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
            Modifier.fillMaxSize()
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
 * 查看器内容报告尺寸恒为 fitted，与测量约束无关：lookahead
 * 重测时若内容跟着约束变尺寸，形变几何会跳。锁定 fitted 后
 * 稳定布局不变。纯逻辑，可测。
 */
internal fun galleryViewerContentSize(
    fittedSize: IntSize,
    lookaheadMaxSize: IntSize,
): IntSize = fittedSize

/**
 * 自定义 layout：外层报告 fitted 尺寸（居中于全屏共享节点），
 * 内层按全屏 viewport 测量、偏移 -fittedTopLeft 放置，使
 * SubSamplingImage 的 onSizeChanged 拿到全屏、tile 按全屏判断，
 * 放大溢出留白区 tile 齐全。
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
    val host = LocalGalleryHost.current
    val density = LocalDensity.current
    // 后台跟随：查看器翻页 settled 后同步滚动本条；完整可见不滚，
    // 部分可见/屏外 animateScrollToItem 居中。无高亮。
    val followIndex = if (viewerOpen && sharedOwner != null &&
        host?.viewer?.owner == sharedOwner
    ) {
        host.viewerIndex
    } else {
        null
    }
    LaunchedEffect(followIndex) {
        val target = followIndex ?: return@LaunchedEffect
        if (target !in urls.indices) return@LaunchedEffect
        val info = listState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == target }
        val fullyVisible = item != null && galleryItemFullyVisible(
            item.offset, item.size,
            info.viewportStartOffset, info.viewportEndOffset,
        )
        if (!fullyVisible) {
            listState.animateScrollToItem(
                target,
                galleryCenterScrollOffset(
                    info.viewportEndOffset - info.viewportStartOffset,
                    with(density) { thumbSize.roundToPx() },
                ),
            )
        }
    }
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
                            .gallerySharedElement(sharedOwner, index, this@AnimatedVisibility, corner = 12.dp)
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .clickable { onOpen(index, aspectRatio) },
                    ) {
                        // 缓存键与查看器同为 url（官方异步图共享要求）：查看器
                        // placeholder 直接命中已解码缩略图，转场不闪空白
                        RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, crossfade = false, decodePx = galleryThumbDecodePx(thumbSize.value, density.density), thumbnailCover = true, cacheKey = url, description = stringResource(R.string.gallery_image_strip_1, index + 1), onAspectRatio = { aspectRatio = it; if (sharedOwner != null) host?.aspectRatios?.put(gallerySharedKey(sharedOwner, index), it) })
                    }
                }
            }
        }
    }
}

/**
 * 全屏看图内容：左右滑动翻同组图片，完整显示整图，关闭缩回当前张
 * 源格。共享节点只挂 settledPage（打开=初始页，翻页落定后移交新
 * 当前页），相邻页普通 fitted 图不误飞行；关闭只在 settled 发生，
 * 翻页中途关闭先落定再关，页偏移不进 bounds。每页独立 zoomState/
 * 子采样，放大直接缩回当前张。手势仲裁 Telephoto 本体：未放大
 * 横滑翻页，放大横拖平移、到边再滑翻页。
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
    val isTarget = host.viewer == viewer
    val coroutineScope = rememberCoroutineScope()
    val pagerState = key(viewer) {
        rememberPagerState(
            initialPage = galleryClampPage(viewer.index, viewer.urls.size),
            pageCount = { viewer.urls.size },
        )
    }
    // 形变落地才启用手势/翻页；关闭开始后锁住
    var morphLanded by remember(viewer) { mutableStateOf(false) }
    var closing by remember(viewer) { mutableStateOf(false) }
    var titleIndex by remember(viewer) {
        mutableStateOf(galleryClampPage(viewer.index, viewer.urls.size))
    }
    LaunchedEffect(viewer, shared, isTarget) {
        if (shared == null) {
            if (host.viewer == viewer && !closing) morphLanded = true
        } else {
            val startedAt = withFrameMillis { it }
            var sawActive = false
            while (true) {
                val now = withFrameMillis { it }
                if (shared.isTransitionActive) sawActive = true
                if (sawActive && !shared.isTransitionActive) break
                if (now - startedAt >= 600L) break
            }
            if (host.viewer == viewer && !closing) morphLanded = true
        }
    }
    // 关闭途中重开：形变中途改向，落地才启用手势
    LaunchedEffect(isTarget) {
        if (isTarget && closing) {
            closing = false
            morphLanded = false
        }
    }
    // 顶栏计数跟随 currentPage，后台跟随跟 settledPage
    LaunchedEffect(pagerState, isTarget) {
        snapshotFlow { pagerState.currentPage }.collect { titleIndex = it }
    }
    LaunchedEffect(pagerState, isTarget) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            if (isTarget) host.updateViewerIndex(page)
        }
    }
    fun finishClose() {
        host.closeViewer()
    }
    fun requestClose() {
        if (closing) return
        closing = true
        morphLanded = false
        if (pagerState.isScrollInProgress) {
            // 翻页中途关闭：先落定到最近页，共享节点偏移归零再关，
            // 落点即该页源格，不把页偏移带进 bounds。
            coroutineScope.launch {
                pagerState.animateScrollToPage(pagerState.currentPage)
                finishClose()
            }
        } else {
            finishClose()
        }
    }
    Nav3Back(enabled = isTarget) { requestClose() }
    FullscreenOverlayShell(
        title = "${titleIndex + 1} / ${viewer.urls.size}",
        onClose = ::requestClose,
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
            userScrollEnabled = morphLanded && !closing && isTarget &&
                viewer.urls.size > 1,
            key = { it },
        ) { page ->
            GalleryViewerPage(
                host = host,
                viewer = viewer,
                page = page,
                scope = scope,
                morphLanded = morphLanded,
                closing = closing,
                isSettledPage = pagerState.settledPage == page,
            )
        }
    }
}

/** 查看器单页：独立 zoomState/子采样/比例，settled 页挂共享节点。 */
@Composable
private fun GalleryViewerPage(
    host: GalleryHostState,
    viewer: GalleryViewerState,
    page: Int,
    scope: AnimatedVisibilityScope,
    morphLanded: Boolean,
    closing: Boolean,
    isSettledPage: Boolean,
) {
    val density = LocalDensity.current
    val url = viewer.urls[page]
    val zoomState = key(viewer.owner, page, url) {
        rememberZoomableState(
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
    val context = LocalContext.current
    val imageLoader = remember(context) { context.imageLoader }
    var subSampling by remember(viewer, page) {
        mutableStateOf<GallerySubSamplingSource?>(null)
    }
    var subSamplingActive by remember(viewer, page) { mutableStateOf(false) }
    val currentSubSampling by rememberUpdatedState(subSampling)
    val currentSubSamplingActive by rememberUpdatedState(subSamplingActive)
    DisposableEffect(viewer, page) {
        onDispose {
            if (!currentSubSamplingActive) currentSubSampling?.source?.close()
        }
    }
    var hiRes by remember(viewer, page) { mutableStateOf(false) }
    LaunchedEffect(zoomState) {
        snapshotFlow { zoomState.contentTransformation.scaleMetadata.userZoom }
            .collect { if (it > 1.01f && !subSamplingActive) hiRes = true }
    }
    // 本页比例：初始页用打开时传入，其余读宿主源格记录；都没有时
    // 全屏 Fit 兜底，加载回调在静止时补比例切 fitted（视觉矩形同）。
    var aspectRatio by remember(viewer, page) {
        mutableStateOf(
            if (page == viewer.index) {
                viewer.aspectRatio
            } else {
                host.aspectRatios[gallerySharedKey(viewer.owner, page)]
            },
        )
    }
    val decodeSize = rememberLargeImageDecodeSize()
    val initialDecodeSize = remember(viewer, page) { decodeSize }
    LaunchedEffect(viewer, page) {
        subSampling = resolveGallerySubSamplingSource(
            context, imageLoader, url, initialDecodeSize,
        )
    }
    val userZoomAtRest by remember(zoomState) {
        derivedStateOf {
            abs(zoomState.contentTransformation.scaleMetadata.userZoom - 1f) <= 0.01f
        }
    }
    LaunchedEffect(subSampling, morphLanded, isSettledPage, userZoomAtRest, closing) {
        if (subSampling != null && morphLanded && isSettledPage &&
            userZoomAtRest && !closing
        ) {
            subSamplingActive = true
        }
    }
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
        LaunchedEffect(zoomState, fittedWidthPx, fittedHeightPx, subSamplingActive) {
            if (!subSamplingActive) {
                zoomState.setContentLocation(
                    ZoomableContentLocation.scaledInsideAndCenterAligned(
                        Size(fittedWidthPx, fittedHeightPx),
                    ),
                )
            }
        }
        val gesturesEnabled = morphLanded && !closing && isSettledPage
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
            // 共享节点=fitted 矩形（尺寸在 sharedElement 左边），
            // 查看器端无 clip，放大溢出铺满全屏
            val sharedModifier = if (isSettledPage) {
                Modifier.size(fittedWidth.dp, fittedHeight.dp)
                    .gallerySharedElement(viewer.owner, page, scope, corner = null)
            } else {
                Modifier.size(fittedWidth.dp, fittedHeight.dp)
            }
            Box(sharedModifier, contentAlignment = Alignment.Center) {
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
                        url,
                        Modifier.requiredSize(
                            fittedWidth.dp, fittedHeight.dp,
                        ).graphicsLayer {
                            transformOrigin = TransformOrigin(0f, 0f)
                            val tr = zoomState.contentTransformation
                            val liveScale = if (tr.isSpecified) {
                                tr.scaleMetadata.userZoom
                            } else {
                                1f
                            }
                            val liveOffset = if (tr.isSpecified) tr.offset else Offset.Zero
                            val translation = galleryZoomTranslation(
                                liveOffset, fittedTopLeft, liveScale,
                            )
                            scaleX = liveScale
                            scaleY = liveScale
                            translationX = translation.x
                            translationY = translation.y
                        },
                        contentScale = if (aspectRatio != null) {
                            ContentScale.Crop
                        } else {
                            ContentScale.Fit
                        },
                        crossfade = false,
                        cacheKey = if (hiRes) "$url#zoom" else url,
                        placeholderKey = url,
                        decodeSize = if (hiRes) {
                            IntSize(decodeSize.width * 2, decodeSize.height * 2)
                        } else {
                            decodeSize
                        },
                        description = stringResource(R.string.gallery_max_y_1),
                        onAspectRatio = { ratio ->
                            host.aspectRatios[
                                gallerySharedKey(viewer.owner, page)
                            ] = ratio
                            if (aspectRatio == null && userZoomAtRest) {
                                aspectRatio = ratio
                            }
                        },
                    )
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
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    // 后台跟随：查看器翻页 settled 后网格同步滚动，完整可见不滚
    val followIndex = if (viewerOpen && host.viewer?.owner == grid.owner) {
        host.viewerIndex
    } else {
        null
    }
    LaunchedEffect(followIndex) {
        val target = followIndex ?: return@LaunchedEffect
        if (target !in group.urls.indices) return@LaunchedEffect
        val info = gridState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == target }
        val fullyVisible = item != null && galleryItemFullyVisible(
            item.offset.y, item.size.height,
            info.viewportStartOffset, info.viewportEndOffset,
        )
        if (!fullyVisible) {
            val cellPx = galleryCellPx(
                galleryGridCellDp(configuration.screenWidthDp.toFloat()),
                density.density,
            )
            gridState.animateScrollToItem(
                target,
                galleryCenterScrollOffset(
                    info.viewportEndOffset - info.viewportStartOffset,
                    cellPx,
                ),
            )
        }
    }
    Nav3Back(enabled = host.grid == grid && !viewerOpen) { host.closeGrid() }
    FullscreenOverlayShell(
        title = "${group.label.text()} · ${group.urls.size}",
        onClose = { host.closeGrid() },
    ) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize().statusBarsPadding()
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
                                .gallerySharedElement(grid.owner, index, this@AnimatedVisibility, corner = 8.dp)
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                .clickable {
                                    if (host.viewer == null) {
                                        host.openViewer(
                                            GalleryViewerState(
                                                owner = grid.owner,
                                                index = index,
                                                urls = group.urls,
                                                aspectRatio = aspectRatio,
                                            ),
                                        )
                                    }
                                },
                        ) {
                            RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, crossfade = false, decodePx = galleryThumbDecodePx(galleryGridCellDp(configuration.screenWidthDp.toFloat()), density.density), thumbnailCover = true, cacheKey = url, description = stringResource(R.string.gallery_image_strip_1, index + 1), onAspectRatio = { aspectRatio = it; host.aspectRatios[gallerySharedKey(grid.owner, index)] = it })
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
    val density = LocalDensity.current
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
                        urls = urls,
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
                            RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, decodePx = galleryThumbDecodePx(52f, density.density), thumbnailCover = true)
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
