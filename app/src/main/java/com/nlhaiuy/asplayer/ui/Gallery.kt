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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.max
import coil3.request.ImageRequest
import coil3.request.crossfade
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
 * Google Photos 双击目标倍数：放大到填满屏幕（裁切填满），以点击位置为中心；
 * 再双击还原。填满倍数由视口与图片宽高比之比决定（Fit 显示时留边越多倍数越大）；
 * 图片宽高比接近屏幕时填满倍数接近 1、双击几乎不动，下限取 2 倍保证可见放大，
 * 上限与捏合最大倍数一致为 5 倍（超宽/超高图填满倍数超过 5 时钳制）。
 */
internal fun googlePhotosDoubleTapZoomFactor(viewportAspect: Float, contentAspect: Float): Float {
    if (!viewportAspect.isFinite() || !contentAspect.isFinite() ||
        viewportAspect <= 0f || contentAspect <= 0f
    ) {
        return 2f
    }
    val ratio = viewportAspect / contentAspect
    val fillFactor = max(ratio, 1f / ratio)
    return max(fillFactor, 2f).coerceAtMost(5f)
}

@Composable
private fun ZoomableImage(url: String) {
    // 缩放/平移交给 Telephoto：捏合以手势中心缩放、平移带边界橡皮筋回弹，
    // 未放大时单指拖动让给 Pager 翻页（组件与嵌套滚动协作）。最大倍数沿用手写版的 5 倍。
    // 双击按 Google Photos：放大到填满屏幕（见 googlePhotosDoubleTapZoomFactor），
    // 以点击位置为中心；已达到或超过目标倍数（包括捏合放大的）再双击还原，
    // 未达到时双击放大到目标倍数。动画用组件默认规格。
    val zoomableState = rememberZoomableState(
        zoomSpec = ZoomSpec(maxZoomFactor = 5f, overzoomEffect = OverzoomEffect.RubberBanding),
    )
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    ZoomableAsyncImage(
        model = ImageRequest.Builder(LocalContext.current)
            .data(url)
            .crossfade(true)
            .build(),
        contentDescription = null,
        state = rememberZoomableImageState(zoomableState),
        modifier = Modifier.fillMaxSize().onSizeChanged { viewportSize = it },
        contentScale = ContentScale.Fit,
        onDoubleClick = { state, centroid ->
            val bounds = state.transformedContentBounds
            val target = if (viewportSize.height > 0 && bounds.height > 0f) {
                googlePhotosDoubleTapZoomFactor(
                    viewportAspect = viewportSize.width.toFloat() / viewportSize.height,
                    contentAspect = bounds.width / bounds.height,
                )
            } else {
                2f
            }
            val current = state.contentTransformation.scale.scaleX
            if (current.isFinite() && current >= target - 0.05f) {
                state.resetZoom()
            } else {
                state.zoomTo(zoomFactor = target, centroid = centroid)
            }
        },
    )
}
