package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** 作品里的插图：一排可横向滚动的缩略图，点一张进入全屏查看。 */
@Composable
internal fun ImageStrip(urls: List<String>, onOpen: (Int) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(urls, key = { index, url -> "$index:$url" }, contentType = { _, _ -> "image" }) { index, url ->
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

/** 全屏看图：左右翻页，双指缩放，双击放大或还原；返回键或右上角关闭。背景随主题。 */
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

@Composable
private fun ZoomableImage(url: String) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 5f)
        val maxX = box.width * (scale - 1f) / 2f
        val maxY = box.height * (scale - 1f) / 2f
        offset = if (scale <= 1f) Offset.Zero else Offset(
            (offset.x + pan.x).coerceIn(-maxX, maxX),
            (offset.y + pan.y).coerceIn(-maxY, maxY),
        )
    }
    RemoteImage(
        url,
        Modifier.fillMaxSize()
            .onSizeChanged { box = it }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                })
            }
            // 没放大时不接管单指拖动，留给 Pager 翻页
            .transformable(transform, canPan = { scale > 1f })
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
        contentScale = ContentScale.Fit,
        // 与卡片/详情同一缓存键：直接命中已缓存的那张，不重新联网取
        // （ASMRONE 封面查看器此前无缓存键、要重取，取不到就空白）
        cacheKey = url,
        crossfade = false,
    )
}
