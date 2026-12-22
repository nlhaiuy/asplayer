package com.nlhaiuy.asplayer.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.nlhaiuy.asplayer.data.ThemeMode

/** 官方默认 type scale：字号/字重/行高/字距全部用 Material 3 令牌，不做自定义收紧。 */
private val typography = Typography()

/**
 * 字体大小档位缩放全部 typography 令牌。不能只靠 LocalDensity fontScale：
 * ModalBottomSheet/Dialog 是独立窗口，窗口自带的 Density 会覆盖应用层提供的，
 * 底部弹窗（如我的标签收藏）就不受字体设置影响。缩放放进主题令牌则全局一致。
 */
private fun Typography.scaled(factor: Float): Typography {
    if (factor == 1f) return this
    fun TextStyle.s() = copy(
        fontSize = if (fontSize.isSpecified) fontSize * factor else fontSize,
        lineHeight = if (lineHeight.isSpecified) lineHeight * factor else lineHeight,
    )
    return Typography(
        displayLarge = displayLarge.s(), displayMedium = displayMedium.s(), displaySmall = displaySmall.s(),
        headlineLarge = headlineLarge.s(), headlineMedium = headlineMedium.s(), headlineSmall = headlineSmall.s(),
        titleLarge = titleLarge.s(), titleMedium = titleMedium.s(), titleSmall = titleSmall.s(),
        bodyLarge = bodyLarge.s(), bodyMedium = bodyMedium.s(), bodySmall = bodySmall.s(),
        labelLarge = labelLarge.s(), labelMedium = labelMedium.s(), labelSmall = labelSmall.s(),
    )
}

/** 页面标题档字号/行高（sp，字体大小标准档）：官方令牌无 18 档，这是用户定的字号。 */
internal const val PAGE_TITLE_FONT_SIZE_SP = 18f
internal const val PAGE_TITLE_LINE_HEIGHT_SP = 24f

/** 页面分区标题/详情 RJ 号大一档 20/26（用户定值，行高沿用原 20sp 时代的 26）。 */
internal const val PAGE_TITLE_LARGE_FONT_SIZE_SP = 20f
internal const val PAGE_TITLE_LARGE_LINE_HEIGHT_SP = 26f

/** 页面标题档字重 Regular 400（用户定值：统一 18sp 那批连同详情右上分区名全部改回 400）。 */
internal val PAGE_TITLE_FONT_WEIGHT = FontWeight.Normal

/**
 * 页面标题共用档 Regular 400：详情右上分区名、分区菜单分区名、下钻页顶栏、Sheet 标题、「筛选」
 * 用 18/24；页面分区标题与详情 RJ 号用大一档 20/26（[large]），全部引用这一份，改字号只改这里。
 * 以 titleMedium（16/24）为基底按比例派生字号/行高，字重覆盖为 [PAGE_TITLE_FONT_WEIGHT]；
 * 按比例派生而非写死 sp，字体大小设置的缩放继续生效。颜色由各表面自己定。
 */
@Composable
internal fun pageTitleStyle(large: Boolean = false): TextStyle {
    val base = MaterialTheme.typography.titleMedium
    val fontSizeSp = if (large) PAGE_TITLE_LARGE_FONT_SIZE_SP else PAGE_TITLE_FONT_SIZE_SP
    val lineHeightSp = if (large) PAGE_TITLE_LARGE_LINE_HEIGHT_SP else PAGE_TITLE_LINE_HEIGHT_SP
    return base.copy(
        fontSize = base.fontSize * (fontSizeSp / 16f),
        lineHeight = base.lineHeight * (lineHeightSp / 24f),
        fontWeight = PAGE_TITLE_FONT_WEIGHT,
    )
}

/** Material 3 Expressive；Android 12 起跟随壁纸取色。 */
@Composable
fun AppTheme(mode: ThemeMode, fontScale: Float = 1f, content: @Composable () -> Unit) {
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
        typography = typography.scaled(fontScale),
    ) {
        // 全应用滚动列表橡皮筋 overscroll 替代系统拉伸（弹窗/表单继承同一工厂）
        ProvideRubberBandOverscroll(content)
    }
}
