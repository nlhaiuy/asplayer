package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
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

private val placeholderPalette = listOf(
    Color(0xFF7A66E0) to Color(0xFF2B2250),
    Color(0xFFD9709B) to Color(0xFF4A1F3D),
    Color(0xFF4FA3C7) to Color(0xFF16324F),
    Color(0xFF52B596) to Color(0xFF123D3A),
    Color(0xFFD99A5B) to Color(0xFF4A2B1C),
    Color(0xFF6F86D6) to Color(0xFF1D2552),
)

fun placeholderBrush(seed: String): Brush {
    val (top, bottom) = placeholderPalette[Files.placeholderColor(seed, placeholderPalette.size)]
    return Brush.linearGradient(listOf(top, bottom))
}

/** 没有封面或图片损坏时，显示由名称生成的渐变封面。 */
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
        Text(
            Files.placeholderGlyph(seed),
            color = Color.White.copy(alpha = 0.92f),
            fontSize = with(LocalDensity.current) { (size * 0.42f).toSp() },
            fontWeight = FontWeight.SemiBold,
        )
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
