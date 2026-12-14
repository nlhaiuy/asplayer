package com.nlhaiuy.asplayer.ui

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.request.ImageRequest
import coil3.request.crossfade
import me.saket.telephoto.zoomable.DynamicZoomSpec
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
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { page ->
            ZoomableImage(urls[page.coerceIn(0, urls.lastIndex)])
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

@Composable
private fun ZoomableImage(url: String) {
    // 缩放/平移交给 Telephoto：捏合以手势中心缩放、平移带边界橡皮筋回弹，
    // 未放大时单指拖动让给 Pager 翻页（组件与嵌套滚动协作）。
    // 倍数都以适配后大小为基准（见 DOUBLE_TAP_ZOOM_FACTOR 注释）：捏合上限
    // 用 DynamicZoomSpec 按初始适配倍数换算成库的绝对倍数，双击用 zoomBy
    // 按当前 userZoom 换算，已放大判定读 scaleMetadata.userZoom。
    // 动画用组件默认规格。
    val zoomableState = rememberZoomableState(
        zoomSpec = DynamicZoomSpec { inputs ->
            val initialScale = initialScaleFactor(
                scaledMaxDimension = inputs.scaledContentBounds.size.maxDimension,
                unscaledMaxDimension = inputs.unscaledContentSize.maxDimension,
            )
            ZoomSpec(
                maxZoomFactor = maxZoomFactorForInitialScale(initialScale),
                overzoomEffect = OverzoomEffect.RubberBanding,
            )
        },
    )
    ZoomableAsyncImage(
        model = ImageRequest.Builder(LocalContext.current)
            .data(url)
            .crossfade(true)
            .build(),
        contentDescription = null,
        state = rememberZoomableImageState(zoomableState),
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Fit,
        onDoubleClick = { state, centroid ->
            val userZoom = state.contentTransformation.scaleMetadata.userZoom
            if (doubleTapShouldReset(userZoom)) {
                state.resetZoom()
            } else {
                state.zoomBy(zoomFactor = doubleTapZoomByFactor(userZoom), centroid = centroid)
            }
        },
    )
}
