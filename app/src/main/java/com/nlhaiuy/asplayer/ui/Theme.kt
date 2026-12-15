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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.isSpecified
import com.nlhaiuy.asplayer.R
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.nlhaiuy.asplayer.data.ThemeMode

/**
 * 全应用字体（Sona typographyFor 同构）：官方默认 type scale 为基底，
 * 15 个基础令牌 + 15 个 emphasized 令牌逐个只换 fontFamily，
 * 字号/行高/字距/字重全部保持 Material 3 默认。汉字不在 Bricolage 内，
 * 走系统回退，与 Sona 相同。
 */
private fun typographyFor(fontFamily: FontFamily): Typography {
    val base = Typography()
    fun TextStyle.f() = copy(fontFamily = fontFamily)
    return Typography(
        displayLarge = base.displayLarge.f(), displayMedium = base.displayMedium.f(), displaySmall = base.displaySmall.f(),
        headlineLarge = base.headlineLarge.f(), headlineMedium = base.headlineMedium.f(), headlineSmall = base.headlineSmall.f(),
        titleLarge = base.titleLarge.f(), titleMedium = base.titleMedium.f(), titleSmall = base.titleSmall.f(),
        bodyLarge = base.bodyLarge.f(), bodyMedium = base.bodyMedium.f(), bodySmall = base.bodySmall.f(),
        labelLarge = base.labelLarge.f(), labelMedium = base.labelMedium.f(), labelSmall = base.labelSmall.f(),
        displayLargeEmphasized = base.displayLargeEmphasized.f(),
        displayMediumEmphasized = base.displayMediumEmphasized.f(),
        displaySmallEmphasized = base.displaySmallEmphasized.f(),
        headlineLargeEmphasized = base.headlineLargeEmphasized.f(),
        headlineMediumEmphasized = base.headlineMediumEmphasized.f(),
        headlineSmallEmphasized = base.headlineSmallEmphasized.f(),
        titleLargeEmphasized = base.titleLargeEmphasized.f(),
        titleMediumEmphasized = base.titleMediumEmphasized.f(),
        titleSmallEmphasized = base.titleSmallEmphasized.f(),
        bodyLargeEmphasized = base.bodyLargeEmphasized.f(),
        bodyMediumEmphasized = base.bodyMediumEmphasized.f(),
        bodySmallEmphasized = base.bodySmallEmphasized.f(),
        labelLargeEmphasized = base.labelLargeEmphasized.f(),
        labelMediumEmphasized = base.labelMediumEmphasized.f(),
        labelSmallEmphasized = base.labelSmallEmphasized.f(),
    )
}

/**
 * 全应用字体（Sona 默认字体 Bricolage Grotesque，OFL-1.1，
 * 取自官方仓库 ateliertriay/bricolage 的静态字重，与 Sona 打包文件哈希一致）。
 * Sona 全应用 typography 都换此字体，asplayer 同此；汉字不在此字体内，
 * 走系统回退——回退链与 Sona 相同。
 */
internal val PlayerFontFamily = FontFamily(
    Font(R.font.bricolage_grotesque_regular, FontWeight.Normal),
    Font(R.font.bricolage_grotesque_medium, FontWeight.Medium),
    Font(R.font.bricolage_grotesque_semibold, FontWeight.SemiBold),
    Font(R.font.bricolage_grotesque_bold, FontWeight.Bold),
)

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
        displayLargeEmphasized = displayLargeEmphasized.s(),
        displayMediumEmphasized = displayMediumEmphasized.s(),
        displaySmallEmphasized = displaySmallEmphasized.s(),
        headlineLargeEmphasized = headlineLargeEmphasized.s(),
        headlineMediumEmphasized = headlineMediumEmphasized.s(),
        headlineSmallEmphasized = headlineSmallEmphasized.s(),
        titleLargeEmphasized = titleLargeEmphasized.s(),
        titleMediumEmphasized = titleMediumEmphasized.s(),
        titleSmallEmphasized = titleSmallEmphasized.s(),
        bodyLargeEmphasized = bodyLargeEmphasized.s(),
        bodyMediumEmphasized = bodyMediumEmphasized.s(),
        bodySmallEmphasized = bodySmallEmphasized.s(),
        labelLargeEmphasized = labelLargeEmphasized.s(),
        labelMediumEmphasized = labelMediumEmphasized.s(),
        labelSmallEmphasized = labelSmallEmphasized.s(),
    )
}

/**
 * 正式版统一页标题档：分区名、作品页 RJ 号、筛选标题共用 20/26，
 * 播放器音频名再小一档用 18/24（与声优行 16sp 差 2sp，层级仍分明）。
 * 以 titleLarge（22/28）为基底按比例缩放，字重保持 titleLarge 的 Regular；
 * 按比例派生而非写死 sp，字体大小设置的缩放继续生效。
 * 这是用户选定的自定义档，不是官方令牌。测试版保持各处原样式（播放器为 Sona 数值）。
 */
@Composable
internal fun unifiedTitleStyle(
    original: TextStyle,
    fontSizeSp: Float = 20f,
    lineHeightSp: Float = 26f,
): TextStyle {
    if (com.nlhaiuy.asplayer.BuildConfig.IS_BETA) return original
    val base = MaterialTheme.typography.titleLarge
    return base.copy(
        fontSize = base.fontSize * (fontSizeSp / 22f),
        lineHeight = base.lineHeight * (lineHeightSp / 28f),
    )
}

/** Material 3 Expressive；Android 12 起跟随壁纸取色。纯黑模式适合关灯听音。 */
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
        typography = typographyFor(PlayerFontFamily).scaled(fontScale),
        content = content,
    )
}
