package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.core.SnapSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nlhaiuy.asplayer.R
import com.nlhaiuy.asplayer.core.FileTree
import me.saket.telephoto.zoomable.DynamicZoomSpec
import me.saket.telephoto.zoomable.EnabledZoomGestures
import me.saket.telephoto.zoomable.OverzoomEffect
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState

/**
 * 缩略图条滚动到第 [index] 张居中所需的滚动偏移（像素）：条目左缘
 * index*(thumb+gap) 减去视口居中余量，首尾钳制到 [0, maxScroll]。
 * 纯逻辑，可测。
 */
internal fun stripScrollTarget(
    index: Int,
    thumbPx: Int,
    gapPx: Int,
    viewportPx: Int,
    maxScrollPx: Int,
): Int {
    if (index < 0 || thumbPx <= 0 || viewportPx <= 0) return 0
    val itemStart = index * (thumbPx + gapPx)
    val centered = itemStart - (viewportPx - thumbPx) / 2
    return centered.coerceIn(0, maxScrollPx.coerceAtLeast(0))
}

/**
 * 作品里的插图：一排可横向滚动的缩略图，点一张进入全屏查看。
 * [selectedIndex] 是查看器当前页（单一来源在调用方）：条自动动画滚动
 * 到那张居中并描边高亮，关掉查看器回到详情时已停在当前图位置。
 */
@Composable
internal fun ImageStrip(
    urls: List<String>,
    thumbSize: androidx.compose.ui.unit.Dp = 104.dp,
    selectedIndex: Int? = null,
    onOpen: (Int) -> Unit,
) {
    // 插画条保持 Row + horizontalScroll（审计 22）：缩略图固定尺寸、解码
    // 上限 360px 不变，急切组合的代价由固定尺寸与 Coil 缓存封顶；跟随
    // 滚动按偏移量算，不改 LazyRow，组合/解码行为零变化。
    val scrollState = rememberScrollState()
    var viewportPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    LaunchedEffect(selectedIndex, viewportPx, thumbSize) {
        val index = selectedIndex ?: return@LaunchedEffect
        if (viewportPx <= 0) return@LaunchedEffect
        val thumbPx = with(density) { thumbSize.roundToPx() }
        val gapPx = with(density) { 8.dp.roundToPx() }
        // 最大滚动量按条目总宽算，不读 ScrollState.maxValue（首帧布局前
        // 它是 Int.MAX_VALUE，居中目标会算过头）。
        val contentPx = urls.size * thumbPx + (urls.size - 1).coerceAtLeast(0) * gapPx
        scrollState.animateScrollTo(
            stripScrollTarget(index, thumbPx, gapPx, viewportPx, contentPx - viewportPx),
        )
    }
    Row(
        // 视口宽必须在 horizontalScroll 外侧量，顺序不能反：onSizeChanged
        // 在内侧时量到的是无界宽测量下的内容全宽，居中余量按全宽算、
        // 滚动目标恒被钳到 0，条不跟随翻页（v2.0.902 真机）。
        Modifier.onSizeChanged { viewportPx = it.width }
            .horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        urls.forEachIndexed { index, url ->
            key("$index:$url") {
                val selected = index == selectedIndex
                Box(
                    Modifier.size(thumbSize).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .then(
                            if (selected) {
                                Modifier.border(
                                    2.dp,
                                    MaterialTheme.colorScheme.primary,
                                    RoundedCornerShape(12.dp),
                                ).semantics { this.selected = true }
                            } else {
                                Modifier
                            },
                        )
                        .clickable { onOpen(index) },
                ) {
                    RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, decodePx = 360, description = stringResource(R.string.gallery_image_strip_1, index + 1))
                }
            }
        }
    }
}

/** 全屏看图：左右翻页，双指/双击缩放（以手势/点击位置为中心），返回键或右上角关闭。背景随主题。 */
@Composable
internal fun ImageViewer(
    urls: List<String>,
    start: Int,
    onPageChange: (Int) -> Unit = {},
    onClose: () -> Unit,
) {
    val pager = rememberPagerState(start.coerceIn(0, (urls.size - 1).coerceAtLeast(0))) { urls.size }
    // 当前页单一来源在调用方：翻页落定后回传，详情缩略图条/网格据此
    // 跟随滚动+高亮；无缩略图条的调用处（详情封面）用默认空回调。
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { onPageChange(it) }
    }
    FullscreenDialog(
        onClose = onClose,
        title = "${pager.currentPage + 1} / ${urls.size}",
        titleStyle = MaterialTheme.typography.labelLarge,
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
                )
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
private fun ZoomableImage(url: String, isActivePage: Boolean) {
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
        gestures = zoomGesturesWhileResetting(isResetting),
        state = rememberZoomableImageState(zoomableState),
        modifier = Modifier.fillMaxSize(),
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
 */
@Composable
internal fun ImageGroupsSection(groups: List<FileTree.ImageGroup>, thumbSize: androidx.compose.ui.unit.Dp = 104.dp) {
    val total = groups.sumOf { it.urls.size }
    var viewer by remember(groups) { mutableStateOf<Pair<List<String>, Int>?>(null) }
    var gridGroup by remember(groups) { mutableStateOf<FileTree.ImageGroup?>(null) }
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
        ) {
            selected = urls to it
            viewer = urls to it
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            groups.forEach { group ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable { gridGroup = group }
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
    gridGroup?.let { group ->
        val gridSelectedIndex = selected?.takeIf { it.first == group.urls }?.second
        val gridState = rememberLazyGridState()
        // 网格跟随查看器当前页：动画滚到当前张（尽量居中）+ 高亮，
        // 与缩略图条同一 selected 来源。
        LaunchedEffect(gridSelectedIndex) {
            val index = gridSelectedIndex ?: return@LaunchedEffect
            val viewport = gridState.layoutInfo.viewportSize.height
            val itemHeight = gridState.layoutInfo.visibleItemsInfo.firstOrNull()?.size?.height ?: 0
            val centerOffset = if (viewport > 0 && itemHeight > 0) {
                -((viewport - itemHeight) / 2)
            } else {
                0
            }
            gridState.animateScrollToItem(index, centerOffset)
        }
        FullscreenDialog(onClose = { gridGroup = null }, title = "${group.label.text()} · ${group.urls.size}") {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize().statusBarsPadding()
                    .padding(start = 8.dp, end = 8.dp, top = 56.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                gridItemsIndexed(group.urls, key = { index, url -> "$index:$url" }, contentType = { _, _ -> "image" }) { index, url ->
                    val isSelected = index == gridSelectedIndex
                    Box(
                        Modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .then(
                                if (isSelected) {
                                    Modifier.border(
                                        2.dp,
                                        MaterialTheme.colorScheme.primary,
                                        RoundedCornerShape(8.dp),
                                    ).semantics { this.selected = true }
                                } else {
                                    Modifier
                                },
                            )
                            .clickable {
                                selected = group.urls to index
                                viewer = group.urls to index
                            },
                    ) {
                        RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, decodePx = 360, description = stringResource(R.string.gallery_image_strip_1, index + 1))
                    }
                }
            }
        }
    }
    viewer?.let { (urls, start) ->
        ImageViewer(
            urls,
            start,
            onPageChange = { page -> selected = urls to page },
        ) { viewer = null }
    }
}
