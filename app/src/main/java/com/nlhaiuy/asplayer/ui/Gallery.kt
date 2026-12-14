package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.core.SnapSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.request.ImageRequest
import coil3.request.crossfade
import me.saket.telephoto.zoomable.DynamicZoomSpec
import me.saket.telephoto.zoomable.EnabledZoomGestures
import me.saket.telephoto.zoomable.OverzoomEffect
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState

/** 作品里的插图：一排可横向滚动的缩略图，点一张进入全屏查看。 */
@Composable
internal fun ImageStrip(urls: List<String>, onOpen: (Int) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(urls) { index, url ->
            Box(
                Modifier.size(104.dp).clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .clickable { onOpen(index) },
            ) {
                RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
    }
}

/** 全屏看图：左右翻页，双指/双击缩放（以手势/点击位置为中心），返回键或右上角关闭。背景随主题。 */
@Composable
internal fun ImageViewer(urls: List<String>, start: Int, onClose: () -> Unit) {
    val pager = rememberPagerState(start.coerceIn(0, (urls.size - 1).coerceAtLeast(0))) { urls.size }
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
            ZoomableImage(
                urls[page.coerceIn(0, urls.lastIndex)],
                isActivePage = !shouldResetZoomOnPageChange(pager.settledPage, page),
            )
        }
    }
}

/**
 * 双击目标倍数：固定 2.5 倍，以点击位置为中心；再双击还原。
 *
 * 倍数基准是屏幕适配后的大小（Telephoto 的 userZoom，适配大小为 1），不是图片
 * 原始像素。Telephoto 的 zoomTo 与 ZoomSpec.maximum 的 factor 都是相对原始
 * 像素的绝对倍数（小图初始放大超过原图时库的 recommend 会把上限同步放大，
 * 大图则不会），直接传 2.5 / 5 会让不同分辨率的图实际放大程度不一：
 * 400px 图适配倍数已达 2.7 会被误判为已放大而双击无反应，3000px 图
 * 双击会放大到约 6.9 倍、捏合上限约 14 倍。所以双击用 zoomBy 按当前
 * userZoom 换算，捏合上限用 DynamicZoomSpec 按初始适配倍数换算。
 */
internal const val DOUBLE_TAP_ZOOM_FACTOR = 2.5f

/** 捏合最大倍数，同样以适配后大小为基准。 */
internal const val MAX_ZOOM_FACTOR = 5f

/** 已放大到双击目标倍数或以上（包括捏合放大的）时双击还原，否则放大到目标倍数。入参为 userZoom。 */
internal fun doubleTapShouldReset(currentUserZoom: Float): Boolean =
    currentUserZoom.isFinite() && currentUserZoom >= DOUBLE_TAP_ZOOM_FACTOR - 0.05f

/** 从当前 userZoom 放大到双击目标所需的 zoomBy 比例；userZoom 未就绪（0/非有限）时按 1 算。 */
internal fun doubleTapZoomByFactor(currentUserZoom: Float): Float {
    val current = currentUserZoom.takeIf { it.isFinite() && it > 0f } ?: 1f
    return DOUBLE_TAP_ZOOM_FACTOR / current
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
    // 缩放/平移交给 Telephoto：捏合以手势中心缩放、平移带边界橡皮筋回弹。
    // 与 Pager 的手势仲裁在库内：能平移时图片消费拖动，到边缘后让给
    // Pager 翻页，未放大时单指拖动直接翻页，不需要开关 userScrollEnabled。
    // 倍数都以适配后大小为基准（见 DOUBLE_TAP_ZOOM_FACTOR 注释）：捏合上限
    // 用 DynamicZoomSpec 按初始适配倍数换算成库的绝对倍数，双击用 zoomBy
    // 按当前 userZoom 换算，已放大判定读 scaleMetadata.userZoom。
    // 动画用组件默认规格。
    // DynamicZoomSpec 与 ImageRequest 必须 remember 住：每次重组新建实例会
    // 让库的 dynamicZoomSpec 状态逐次失效、图片请求逐次重建。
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
    if (!isActivePage) {
        // 官方接法：页离开当前位立即无动画重置，翻回时是未放大状态。
        LaunchedEffect(Unit) {
            zoomableState.resetZoom(animationSpec = SnapSpec())
        }
    }
    val context = LocalContext.current
    val request = remember(url, context) {
        ImageRequest.Builder(context)
            .data(url)
            .crossfade(true)
            .build()
    }
    ZoomableAsyncImage(
        model = request,
        contentDescription = null,
        gestures = zoomGesturesWhileResetting(isResetting),
        state = rememberZoomableImageState(zoomableState),
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Fit,
        onDoubleClick = { state, centroid ->
            val userZoom = state.contentTransformation.scaleMetadata.userZoom
            if (doubleTapShouldReset(userZoom)) {
                isResetting = true
                try {
                    state.resetZoom()
                } finally {
                    isResetting = false
                }
            } else {
                state.zoomBy(zoomFactor = doubleTapZoomByFactor(userZoom), centroid = centroid)
            }
        },
    )
}
