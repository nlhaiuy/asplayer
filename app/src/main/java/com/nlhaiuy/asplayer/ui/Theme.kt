package com.nlhaiuy.asplayer.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.nlhaiuy.asplayer.data.ThemeMode

private fun TextStyle.sized(size: Float, line: Float, weight: FontWeight = fontWeight ?: FontWeight.Normal) =
    copy(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = 0.sp)

/** 全局字号：中文与日文在默认档位下偏大偏松，这里整体收紧。 */
private val typography = Typography().let {
    it.copy(
        headlineSmall = it.headlineSmall.sized(21f, 28f, FontWeight.Bold),
        titleLarge = it.titleLarge.sized(18f, 25f, FontWeight.SemiBold),
        titleMedium = it.titleMedium.sized(15f, 21f, FontWeight.SemiBold),
        titleSmall = it.titleSmall.sized(14f, 20f, FontWeight.SemiBold),
        bodyLarge = it.bodyLarge.sized(15f, 22f),
        bodyMedium = it.bodyMedium.sized(13.5f, 20f),
        bodySmall = it.bodySmall.sized(12.5f, 17f),
    )
}

/** Material 3 Expressive；Android 12 起跟随壁纸取色。纯黑模式适合关灯听音。 */
@Composable
fun AppTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        else -> true
    }
    val context = LocalContext.current
    var colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> expressiveLightColorScheme()
    }
    if (mode == ThemeMode.BLACK) {
        colors = colors.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color.Black,
            surfaceContainer = Color(0xFF0D0D10),
            surfaceContainerHigh = Color(0xFF151519),
        )
    }
    // 容器色统一用淡主色调：部分系统配色的次级容器偏深，按钮和标签会显得很重
    val soft = lerp(colors.surface, colors.primary, if (dark) 0.28f else 0.16f)
    colors = colors.copy(
        secondaryContainer = soft,
        onSecondaryContainer = colors.onSurface,
        primaryContainer = soft,
        onPrimaryContainer = colors.onSurface,
    )
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = MotionScheme.expressive(),
        typography = typography,
        content = content,
    )
}
