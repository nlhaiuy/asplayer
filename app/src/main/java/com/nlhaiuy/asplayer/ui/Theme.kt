package com.nlhaiuy.asplayer.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.nlhaiuy.asplayer.data.ThemeMode

/** 取色过渡量化档数（自选，见 AppTheme 内注释）：350ms 分 16 档。 */
internal const val COVER_COLOR_STEPS = 16

/** 过渡进度落到的档位 0..[COVER_COLOR_STEPS]；越界/NaN 按端点钳住。 */
internal fun coverColorStep(progress: Float): Int =
    if (progress.isNaN()) 0
    else (progress.coerceIn(0f, 1f) * COVER_COLOR_STEPS).toInt().coerceAtMost(COVER_COLOR_STEPS)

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

/**
 * Material 3 Expressive；Android 12 起跟随壁纸取色。
 * 封面取色开启且有当前播放封面种子色时，全应用配色改由封面种子生成（SPEC_2025，
 * 见 CoverColor.kt），深浅仍由 [mode] 决定；无种子（无播放/无封面/视频/取色失败）
 * 回退壁纸动态色。scheme 切换全角色单 progress 350ms 过渡（Sona 同做法），
 * 中途改目标从当前显示色续接，不跳变。无纯黑模式，封面 scheme 的 surface 按规格取值。
 */
@Composable
fun AppTheme(
    mode: ThemeMode,
    fontScale: Float = 1f,
    coverSeed: Int? = null,
    coverColorEnabled: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        else -> true
    }
    val context = LocalContext.current
    val coverScheme = remember(coverSeed, dark, coverColorEnabled) {
        if (coverColorEnabled && coverSeed != null) coverColorScheme(coverSeed, dark) else null
    }
    // 回退配色只随深浅变化重建：取色过渡逐帧重组时不再每帧重建动态配色
    // （审计 21）。深浅/壁纸动态色变化走配置变更重建 Activity，不靠这里感知。
    val fallback: ColorScheme = remember(dark, context) {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            dark -> darkColorScheme()
            else -> expressiveLightColorScheme()
        }
    }
    val target: ColorScheme = coverScheme ?: fallback
    // 全角色单 progress 过渡：from 记动画开始时的显示色，progress 0→1 后落定 target
    var from by remember { mutableStateOf(target) }
    var shown by remember { mutableStateOf(target) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(target) {
        if (shown == target) return@LaunchedEffect
        from = shown
        progress.snapTo(0f)
        // 步进量化（审计 21，第二批自选 16 档）：350ms 内只在跨档时写 shown，
        // 全树配色失效从逐帧（120Hz 约 42 次）降到最多 16 次；每档约 22ms、
        // 颜色混合步进 1/16，切歌取色仍是连续过渡观感，终点仍精确落 target。
        var lastStep = -1
        progress.animateTo(1f, tween(350)) {
            val step = coverColorStep(value)
            if (step != lastStep) {
                lastStep = step
                shown = lerpColorScheme(from, target, step.toFloat() / COVER_COLOR_STEPS)
            }
        }
        shown = target
    }
    val colors = shown
    val view = LocalView.current
    // 过渡逐帧重组时不重复写窗口栏外观；只在深浅/窗口变化时写（审计 21）
    SideEffect(dark, view) {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    // motion/字体令牌与配色过渡无关：remember 住，过渡逐帧不重建（审计 21）
    val motionScheme = remember { MotionScheme.expressive() }
    val scaledTypography = remember(fontScale) { typography.scaled(fontScale) }
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = motionScheme,
        typography = scaledTypography,
    ) {
        // 全应用滚动列表橡皮筋 overscroll 替代系统拉伸（弹窗/表单继承同一工厂）
        ProvideRubberBandOverscroll(content)
    }
}
