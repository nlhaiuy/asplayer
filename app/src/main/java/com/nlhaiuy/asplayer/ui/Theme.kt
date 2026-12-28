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
import com.nlhaiuy.asplayer.data.GlobalThemeSource
import com.nlhaiuy.asplayer.data.PlayerThemeSource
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
 * 播放器子树配色（播放页+迷你栏）：播放器主题选封面取色时由 [AppTheme] 提供，
 * [PlayerTheme] 包住播放器表面单独换 colorScheme；跟随全局时为 null 不覆盖。
 * Snackbar/更新横幅等全局浮层不在播放器子树内，归全局色。
 */
internal val LocalPlayerColorScheme =
    androidx.compose.runtime.compositionLocalOf<ColorScheme?> { null }

/**
 * 应用实际生效的深浅（外观模式解析后：跟随系统取系统、浅色恒浅、深色恒深），
 * 由 [AppTheme] 提供。需要按深浅选色的表面读这里，不要直接读系统深浅——
 * 应用强制浅/深与系统不一致时，系统值会选错（价格青蓝曾因此浅底浅字）。
 */
internal val LocalDarkTheme =
    androidx.compose.runtime.compositionLocalOf { false }

/** 播放器表面主题：有独立配色时只换 colorScheme，字体/形状令牌沿用全局。 */
@Composable
internal fun PlayerTheme(content: @Composable () -> Unit) {
    val scheme = LocalPlayerColorScheme.current
    if (scheme == null) {
        content()
    } else {
        MaterialTheme(
            colorScheme = scheme,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes,
            content = content,
        )
    }
}

/** scheme 切换全角色单 progress 350ms 过渡，16 档量化（审计 21），中途改目标从当前显示色续接。 */
@Composable
private fun rememberAnimatedScheme(target: ColorScheme): ColorScheme {
    var from by remember { mutableStateOf(target) }
    var shown by remember { mutableStateOf(target) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(target) {
        if (shown == target) return@LaunchedEffect
        from = shown
        progress.snapTo(0f)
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
    return shown
}

/**
 * Material 3 Expressive。全局主题三来源：壁纸动态色（Android 12+）/ 固定种子色 /
 * 当前播放封面取色（SPEC_2025，见 CoverColor.kt）；播放器主题独立二选：
 * 跟随全局，或始终封面取色（全局钉种子色时播放器仍随封面）。深浅由 [mode] 决定。
 * 无封面种子（无播放/无封面/视频/取色失败）时封面来源回退：全局回壁纸色，
 * 播放器回全局目标色。无纯黑模式。
 */
@Composable
fun AppTheme(
    mode: ThemeMode,
    fontScale: Float = 1f,
    coverSeed: Int? = null,
    globalSource: GlobalThemeSource = GlobalThemeSource.COVER,
    seedColor: Int = 0xFF6E56CF.toInt(),
    playerSource: PlayerThemeSource = PlayerThemeSource.FOLLOW_GLOBAL,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        else -> true
    }
    val context = LocalContext.current
    // 配色只算用到的（冷启动治本）：壁纸仅全局选壁纸、或封面来源无种子
    // 回退时才建；种子仅全局选种子；封面仅任一来源选封面且有种子。
    // remember 键含来源，切换来源时按需补建，显示结果与全算一致。
    val needWallpaper = globalSource == GlobalThemeSource.WALLPAPER ||
        (globalSource == GlobalThemeSource.COVER && coverSeed == null)
    val wallpaper: ColorScheme? = remember(dark, context, needWallpaper) {
        if (!needWallpaper) null else when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            dark -> darkColorScheme()
            else -> expressiveLightColorScheme()
        }
    }
    val needCover = globalSource == GlobalThemeSource.COVER ||
        playerSource == PlayerThemeSource.COVER
    val coverScheme = remember(coverSeed, dark, needCover) {
        if (needCover) coverSeed?.let { coverColorScheme(it, dark) } else null
    }
    val seedScheme = remember(seedColor, dark, globalSource) {
        if (globalSource == GlobalThemeSource.SEED) coverColorScheme(seedColor, dark) else null
    }
    val globalTarget: ColorScheme = when (globalSource) {
        GlobalThemeSource.WALLPAPER -> wallpaper!!
        GlobalThemeSource.SEED -> seedScheme!!
        GlobalThemeSource.COVER -> coverScheme ?: wallpaper!!
    }
    val globalShown = rememberAnimatedScheme(globalTarget)
    // 播放器独立取色时单独一条过渡，只失效播放器子树；跟随全局直接用全局显示色，
    // 不另跑动画免得两套进度错位。无封面种子时目标回全局目标色。
    val playerTarget: ColorScheme =
        if (playerSource == PlayerThemeSource.COVER) coverScheme ?: globalTarget else globalTarget
    val playerAnimated = rememberAnimatedScheme(playerTarget)
    val playerShown =
        if (playerSource == PlayerThemeSource.COVER) playerAnimated else null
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
        colorScheme = globalShown,
        motionScheme = motionScheme,
        typography = scaledTypography,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            LocalPlayerColorScheme provides playerShown,
            LocalDarkTheme provides dark,
        ) {
            // 全应用滚动列表橡皮筋 overscroll 替代系统拉伸（弹窗/表单继承同一工厂）
            ProvideRubberBandOverscroll(content)
        }
    }
}
