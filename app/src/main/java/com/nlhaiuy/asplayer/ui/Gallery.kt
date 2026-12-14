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

/** 双击目标倍数：固定 2.5 倍，以点击位置为中心；再双击还原。 */
internal const val DOUBLE_TAP_ZOOM_FACTOR = 2.5f

/** 已放大到双击目标倍数或以上（包括捏合放大的）时双击还原，否则放大到目标倍数。 */
internal fun doubleTapShouldReset(currentZoomFactor: Float): Boolean =
    currentZoomFactor.isFinite() && currentZoomFactor >= DOUBLE_TAP_ZOOM_FACTOR - 0.05f

@Composable
private fun ZoomableImage(url: String) {
    // 缩放/平移交给 Telephoto：捏合以手势中心缩放、平移带边界橡皮筋回弹，
    // 未放大时单指拖动让给 Pager 翻页（组件与嵌套滚动协作）。最大倍数沿用手写版的 5 倍。
    // 双击固定放大到 2.5 倍，以点击位置为中心；已达到或超过 2.5 倍
    // （包括捏合放大的）再双击还原，未达到时双击放大到 2.5 倍。动画用组件默认规格。
    val zoomableState = rememberZoomableState(
        zoomSpec = ZoomSpec(maxZoomFactor = 5f, overzoomEffect = OverzoomEffect.RubberBanding),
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
            val current = state.contentTransformation.scale.scaleX
            if (doubleTapShouldReset(current)) {
                state.resetZoom()
            } else {
                state.zoomTo(zoomFactor = DOUBLE_TAP_ZOOM_FACTOR, centroid = centroid)
            }
        },
    )
}
