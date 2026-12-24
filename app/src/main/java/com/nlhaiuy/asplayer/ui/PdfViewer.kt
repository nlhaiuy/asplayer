package com.nlhaiuy.asplayer.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.nlhaiuy.asplayer.R
import androidx.compose.ui.res.stringResource

/**
 * 渲染页位图缓存上限（自选，审计 24）：按字节封顶 32MB。单页 1080 宽、
 * A4 比例约 1080×1527×4B≈6.6MB，即常驻约 4–5 页（当前页±2 回滚不重渲染）；
 * 长页（高钳 4096）单页约 17.7MB 时只留 1–2 页，不会随页数涨爆内存。
 */
internal const val PDF_PAGE_CACHE_KB = 32 * 1024

/**
 * 内置 PDF 查看（官方 PdfRenderer）：逐页懒渲染成位图纵向滚动，
 * 只渲染可见页附近，不把整本读进内存。渲染串行化（PdfRenderer 非线程安全）。
 */
@Composable
internal fun PdfViewer(name: String, onClose: () -> Unit, loadFile: suspend () -> File?) {
    var renderer by remember(name) { mutableStateOf<PdfRenderer?>(null) }
    var failed by remember(name) { mutableStateOf(false) }
    val lock = remember(name) { Any() }
    // 渲染页 LRU（审计 24）：回滚到看过的页直接取位图，不再走 PdfRenderer 重渲染；
    // 淘汰的位图不 recycle——可能正被 Image 绘制，交给 GC，引用在组合状态里保活。
    val pageCache = remember(name) {
        object : LruCache<Int, Bitmap>(PDF_PAGE_CACHE_KB) {
            override fun sizeOf(key: Int, value: Bitmap): Int =
                (value.byteCount / 1024).coerceAtLeast(1)
        }
    }
    val holder = remember(name) { arrayOfNulls<Any>(2) } // [fd, renderer]，关闭时释放
    LaunchedEffect(name) {
        val file = withContext(Dispatchers.IO) { loadFile() }
        if (file == null) {
            failed = true
            return@LaunchedEffect
        }
        runCatching {
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val opened = PdfRenderer(fd)
            holder[0] = fd
            holder[1] = opened
            renderer = opened
        }.onFailure { failed = true }
    }
    DisposableEffect(name) {
        onDispose {
            pageCache.evictAll()
            synchronized(lock) {
                runCatching { (holder[1] as? PdfRenderer)?.close() }
                runCatching { (holder[0] as? ParcelFileDescriptor)?.close() }
            }
        }
    }
    val pages = renderer?.pageCount ?: 0
    FullscreenDialog(
        onClose = onClose,
        title = if (pages > 0) stringResource(R.string.pdf_viewer_pages_1, name, pages) else name,
    ) {
        when {
            failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.pdf_viewer_pages_2), style = MaterialTheme.typography.bodyLarge)
            }
            renderer == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.crash_logs_text_1), style = MaterialTheme.typography.bodyLarge)
            }
            else -> LazyColumn(
                Modifier.fillMaxSize().statusBarsPadding()
                    .padding(start = 8.dp, end = 8.dp, top = 56.dp, bottom = 16.dp),
            ) {
                items(pages, key = { it }, contentType = { "pdf-page" }) { page ->
                    PdfPage(renderer!!, lock, page, pageCache)
                }
            }
        }
    }
}

@Composable
private fun PdfPage(renderer: PdfRenderer, lock: Any, page: Int, pageCache: LruCache<Int, Bitmap>) {
    // 缓存命中首帧即有图（不闪页码占位）；未命中才异步渲染并回填缓存。
    val bitmap by produceState<Bitmap?>(pageCache.get(page), renderer, page) {
        if (value == null) value = withContext(Dispatchers.Default) {
            pageCache.get(page) ?: synchronized(lock) {
                // 锁内再查一次：同页可能刚被相邻预组合渲染完
                pageCache.get(page) ?: runCatching {
                    renderer.openPage(page).use { pdfPage ->
                        val width = 1080
                        val height = (width.toLong() * pdfPage.height / pdfPage.width.coerceAtLeast(1))
                            .toInt().coerceIn(1, 4096)
                        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bmp ->
                            bmp.eraseColor(Color.WHITE)
                            pdfPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }.getOrNull()?.also { pageCache.put(page, it) }
            }
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(
            bmp.asImageBitmap(),
            contentDescription = stringResource(R.string.pdf_viewer_bmp_1, page + 1),
            modifier = Modifier.fillMaxWidth().aspectRatio(bmp.width.toFloat() / bmp.height),
            contentScale = ContentScale.FillWidth,
        )
    } else {
        Box(Modifier.fillMaxWidth().aspectRatio(0.707f), contentAlignment = Alignment.Center) {
            Text("${page + 1}", style = MaterialTheme.typography.labelLarge)
        }
    }
}
