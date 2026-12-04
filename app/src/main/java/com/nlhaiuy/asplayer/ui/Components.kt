package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.nlhaiuy.asplayer.R
import com.nlhaiuy.asplayer.data.Files

val Accent = Color(0xFF8E7CFF)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) {
        darkColorScheme(
            primary = Accent,
            background = Color.Black,
            surface = Color(0xFF1C1C1E),
            onBackground = Color.White,
            onSurface = Color.White,
            onSurfaceVariant = Color(0xFF98989F),
            outlineVariant = Color(0xFF38383A),
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF6A55E8),
            background = Color(0xFFF2F2F7),
            surface = Color.White,
            onBackground = Color.Black,
            onSurface = Color.Black,
            onSurfaceVariant = Color(0xFF6C6C70),
            outlineVariant = Color(0xFFD1D1D6),
        )
    }
    MaterialTheme(colorScheme = colors, content = content)
}

/** 液态玻璃风格：半透明底色 + 顶部高光描边 + 柔和投影。 */
@Composable
fun Modifier.glass(shape: Shape = RoundedCornerShape(32.dp)): Modifier {
    val surface = MaterialTheme.colorScheme.surface
    return this
        .shadow(18.dp, shape, ambientColor = Color.Black.copy(alpha = 0.3f))
        .clip(shape)
        .background(surface.copy(alpha = 0.94f))
        .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.Transparent)))
        .border(
            0.8.dp,
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.06f))),
            shape,
        )
}

// 夜空配色：顶部深色，底部浅色
private val placeholderPalette = listOf(
    Color(0xFF3E347F) to Color(0xFFF6A6C1),
    Color(0xFF25477C) to Color(0xFF9FD8E8),
    Color(0xFF5A2F6B) to Color(0xFFFFB59E),
    Color(0xFF1F5361) to Color(0xFFB9E8C9),
    Color(0xFF2B2D63) to Color(0xFFA9A0F0),
    Color(0xFF6B3358) to Color(0xFFFFC9DA),
)

fun placeholderBrush(seed: String): Brush {
    val (top, bottom) = placeholderPalette[Files.placeholderColor(seed, placeholderPalette.size)]
    return Brush.verticalGradient(listOf(top, bottom))
}

/** 没有封面或图片损坏时，显示动漫风默认封面，天空配色由名称决定。 */
@Composable
fun Cover(uri: String?, seed: String, size: Dp, corner: Dp = 10.dp, modifier: Modifier = Modifier) {
    var failed by remember(uri) { mutableStateOf(false) }
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(placeholderBrush(seed)),
        contentAlignment = Alignment.Center,
    ) {
        // 矢量图按自适应图标的画布绘制，放大 1.5 倍后取中间可视区域
        listOf(R.drawable.ic_art_decor, R.drawable.ic_launcher_foreground).forEach {
            Image(painterResource(it), null, Modifier.fillMaxSize().scale(1.5f))
        }
        if (uri != null && !failed) {
            AsyncImage(
                uri,
                null,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onError = { failed = true },
            )
        }
    }
}
