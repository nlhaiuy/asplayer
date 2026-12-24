package com.nlhaiuy.asplayer.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.core.graphics.scale
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.dynamiccolor.DynamicScheme
import com.materialkolor.dynamiccolor.MaterialDynamicColors
import com.materialkolor.hct.Hct
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.scheme.SchemeMonochrome
import com.materialkolor.scheme.SchemeNeutral
import com.materialkolor.scheme.SchemeTonalSpot
import com.materialkolor.score.Score
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 封面取色（全应用主题随当前播放封面变色）。
 *
 * 管线照 Sona 的成熟做法（读其 v1.12.4 源码 CoverColors/ThemeColor 后用自己的代码重写，
 * 未复制源码）：封面缩到最长边 128px → QuantizerCelebi 量化 128 色 →
 * Score(desired=1, filter=true) 按色相覆盖×鲜艳度选种子色，filter 避开不适合做主题的脏色；
 * 种子 chroma 自适应 style（<4 Monochrome、<12 Neutral、其余 TonalSpot，阈值来自 Sona），
 * 防近灰封面被硬拉饱和。Sona 的 Vivid 手工铺色不照搬。
 *
 * 与 Sona 的差异：配色规格用 SPEC_2025（现有 material-color-utilities 6.1.0 引擎，
 * Sona 的 MaterialKolor 5.x 是 SPEC_2021）。Compose ColorScheme 装不下 SPEC_2025 的
 * dim 新角色（primaryDim 等），只取其余 48 角色的 2025 取值，逐角色手写映射，
 * 零新增依赖（不加 material-kolor Compose 适配层）。
 */

/** 取色采样最长边（px）：Sona 同值，够分辨封面颜色又快。 */
internal const val COVER_SAMPLE_SIZE = 128

/** 量化目标色数：Sona 同值。 */
internal const val COVER_QUANTIZE_COLORS = 128

/** 种子 style 自适应（阈值来自 Sona ThemeColor.paletteStyleFor）。 */
internal enum class CoverSchemeStyle { MONOCHROME, NEUTRAL, TONAL_SPOT }

internal fun coverSchemeStyle(chroma: Double): CoverSchemeStyle = when {
    chroma < 4.0 -> CoverSchemeStyle.MONOCHROME
    chroma < 12.0 -> CoverSchemeStyle.NEUTRAL
    else -> CoverSchemeStyle.TONAL_SPOT
}

/**
 * 像素 → 种子色 ARGB；没有适合做主题的颜色（全被 filter 掉）返回 null，调用方回退壁纸动态色。
 * Score 的 fallback 传 0 作哨兵：返回 0 即无可用种子（真实种子 alpha 恒为 FF，不会是 0）。
 */
internal fun coverSeedFromPixels(pixels: IntArray): Int? {
    if (pixels.isEmpty()) return null
    val seed = Score.score(
        QuantizerCelebi.quantize(pixels, COVER_QUANTIZE_COLORS),
        desired = 1,
        fallbackColorArgb = 0,
        filter = true,
    ).firstOrNull() ?: return null
    return seed.takeIf { it != 0 }
}

/** Bitmap → 种子色：先缩到最长边 128px 再读像素（须为软件 Bitmap，硬件位图读不了像素）。 */
internal fun coverSeedFromBitmap(bitmap: Bitmap): Int? {
    val scale = COVER_SAMPLE_SIZE.toFloat() / maxOf(bitmap.width, bitmap.height)
    val sample = if (scale < 1f) {
        bitmap.scale(
            (bitmap.width * scale).roundToInt().coerceAtLeast(1),
            (bitmap.height * scale).roundToInt().coerceAtLeast(1),
        )
    } else {
        bitmap
    }
    val pixels = IntArray(sample.width * sample.height)
    sample.getPixels(pixels, 0, sample.width, 0, 0, sample.width, sample.height)
    return coverSeedFromPixels(pixels)
}

/**
 * 封面种子色内存缓存：按封面地址记种子，连切歌回同一作品免重算。
 * 上限 64 条，满了清掉最旧的一半（简单淘汰，种子重算成本毫秒级）。
 */
internal object CoverSeedCache {
    private const val MAX_ENTRIES = 64
    private val cache = LinkedHashMap<String, Int?>()

    @Synchronized
    fun get(key: String): Int?? = if (cache.containsKey(key)) cache[key] else null

    @Synchronized
    fun contains(key: String): Boolean = cache.containsKey(key)

    @Synchronized
    fun put(key: String, seed: Int?) {
        if (cache.size >= MAX_ENTRIES && !cache.containsKey(key)) {
            val evict = cache.keys.take(MAX_ENTRIES / 2)
            evict.forEach { cache.remove(it) }
        }
        cache[key] = seed
    }
}

/**
 * 按封面地址取种子色：走 Coil 单例加载（与界面封面同一缓存、同一 Referer 规则，
 * 取色封面与显示封面一致），解码上限 128px、禁硬件位图。失败/无可用色返回 null。
 * 在 IO 线程执行，调用方用 LaunchedEffect 键控封面地址，连切歌自动取消只应用最后一张。
 */
internal suspend fun loadCoverSeed(context: Context, coverUri: String): Int? {
    if (CoverSeedCache.contains(coverUri)) return CoverSeedCache.get(coverUri)
    val seed = withContext(Dispatchers.IO) {
        runCatching {
            val request = ImageRequest.Builder(context)
                .data(coverUri)
                .size(COVER_SAMPLE_SIZE, COVER_SAMPLE_SIZE)
                .allowHardware(false)
                // 只读内存缓存：128px 软件位图不写回同键条目，
                // 不顶掉界面正在用的大图、免得显示端再解一遍（同详情/看图双解码一类）
                .memoryCachePolicy(CachePolicy.READ_ONLY)
                .build()
            val image = SingletonImageLoader.get(context).execute(request).image
            val bitmap = (image as? BitmapImage)?.bitmap ?: return@runCatching null
            coverSeedFromBitmap(bitmap)
        }.getOrNull()
    }
    CoverSeedCache.put(coverUri, seed)
    return seed
}

/** 种子色 → SPEC_2025 全角色 scheme（48 角色逐个映射，dim 新角色 Compose 装不下、不用）。 */
internal fun coverColorScheme(seedArgb: Int, dark: Boolean): ColorScheme {
    val hct = Hct.fromInt(seedArgb)
    val scheme: DynamicScheme = when (coverSchemeStyle(hct.chroma)) {
        CoverSchemeStyle.MONOCHROME ->
            SchemeMonochrome(hct, dark, 0.0, ColorSpec.SpecVersion.SPEC_2025)
        CoverSchemeStyle.NEUTRAL ->
            SchemeNeutral(hct, dark, 0.0, ColorSpec.SpecVersion.SPEC_2025)
        CoverSchemeStyle.TONAL_SPOT ->
            SchemeTonalSpot(hct, dark, 0.0, ColorSpec.SpecVersion.SPEC_2025)
    }
    val colors = MaterialDynamicColors()
    fun role(color: com.materialkolor.dynamiccolor.DynamicColor) = Color(color.getArgb(scheme))
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = role(colors.primary),
        onPrimary = role(colors.onPrimary),
        primaryContainer = role(colors.primaryContainer),
        onPrimaryContainer = role(colors.onPrimaryContainer),
        inversePrimary = role(colors.inversePrimary),
        secondary = role(colors.secondary),
        onSecondary = role(colors.onSecondary),
        secondaryContainer = role(colors.secondaryContainer),
        onSecondaryContainer = role(colors.onSecondaryContainer),
        tertiary = role(colors.tertiary),
        onTertiary = role(colors.onTertiary),
        tertiaryContainer = role(colors.tertiaryContainer),
        onTertiaryContainer = role(colors.onTertiaryContainer),
        background = role(colors.background),
        onBackground = role(colors.onBackground),
        surface = role(colors.surface),
        onSurface = role(colors.onSurface),
        surfaceVariant = role(colors.surfaceVariant),
        onSurfaceVariant = role(colors.onSurfaceVariant),
        surfaceTint = role(colors.surfaceTint),
        inverseSurface = role(colors.inverseSurface),
        inverseOnSurface = role(colors.inverseOnSurface),
        error = role(colors.error),
        onError = role(colors.onError),
        errorContainer = role(colors.errorContainer),
        onErrorContainer = role(colors.onErrorContainer),
        outline = role(colors.outline),
        outlineVariant = role(colors.outlineVariant),
        scrim = role(colors.scrim),
        surfaceBright = role(colors.surfaceBright),
        surfaceDim = role(colors.surfaceDim),
        surfaceContainerLowest = role(colors.surfaceContainerLowest),
        surfaceContainerLow = role(colors.surfaceContainerLow),
        surfaceContainer = role(colors.surfaceContainer),
        surfaceContainerHigh = role(colors.surfaceContainerHigh),
        surfaceContainerHighest = role(colors.surfaceContainerHighest),
        primaryFixed = role(colors.primaryFixed),
        primaryFixedDim = role(colors.primaryFixedDim),
        onPrimaryFixed = role(colors.onPrimaryFixed),
        onPrimaryFixedVariant = role(colors.onPrimaryFixedVariant),
        secondaryFixed = role(colors.secondaryFixed),
        secondaryFixedDim = role(colors.secondaryFixedDim),
        onSecondaryFixed = role(colors.onSecondaryFixed),
        onSecondaryFixedVariant = role(colors.onSecondaryFixedVariant),
        tertiaryFixed = role(colors.tertiaryFixed),
        tertiaryFixedDim = role(colors.tertiaryFixedDim),
        onTertiaryFixed = role(colors.onTertiaryFixed),
        onTertiaryFixedVariant = role(colors.onTertiaryFixedVariant),
    )
}

/** 两套 scheme 全角色同一进度插值（Sona 单 progress 过渡的做法），中途改目标从当前色续接。 */
internal fun lerpColorScheme(from: ColorScheme, to: ColorScheme, fraction: Float): ColorScheme {
    if (fraction <= 0f) return from
    if (fraction >= 1f) return to
    fun c(a: Color, b: Color) = lerp(a, b, fraction)
    return to.copy(
        primary = c(from.primary, to.primary),
        onPrimary = c(from.onPrimary, to.onPrimary),
        primaryContainer = c(from.primaryContainer, to.primaryContainer),
        onPrimaryContainer = c(from.onPrimaryContainer, to.onPrimaryContainer),
        inversePrimary = c(from.inversePrimary, to.inversePrimary),
        secondary = c(from.secondary, to.secondary),
        onSecondary = c(from.onSecondary, to.onSecondary),
        secondaryContainer = c(from.secondaryContainer, to.secondaryContainer),
        onSecondaryContainer = c(from.onSecondaryContainer, to.onSecondaryContainer),
        tertiary = c(from.tertiary, to.tertiary),
        onTertiary = c(from.onTertiary, to.onTertiary),
        tertiaryContainer = c(from.tertiaryContainer, to.tertiaryContainer),
        onTertiaryContainer = c(from.onTertiaryContainer, to.onTertiaryContainer),
        background = c(from.background, to.background),
        onBackground = c(from.onBackground, to.onBackground),
        surface = c(from.surface, to.surface),
        onSurface = c(from.onSurface, to.onSurface),
        surfaceVariant = c(from.surfaceVariant, to.surfaceVariant),
        onSurfaceVariant = c(from.onSurfaceVariant, to.onSurfaceVariant),
        surfaceTint = c(from.surfaceTint, to.surfaceTint),
        inverseSurface = c(from.inverseSurface, to.inverseSurface),
        inverseOnSurface = c(from.inverseOnSurface, to.inverseOnSurface),
        error = c(from.error, to.error),
        onError = c(from.onError, to.onError),
        errorContainer = c(from.errorContainer, to.errorContainer),
        onErrorContainer = c(from.onErrorContainer, to.onErrorContainer),
        outline = c(from.outline, to.outline),
        outlineVariant = c(from.outlineVariant, to.outlineVariant),
        scrim = c(from.scrim, to.scrim),
        surfaceBright = c(from.surfaceBright, to.surfaceBright),
        surfaceDim = c(from.surfaceDim, to.surfaceDim),
        surfaceContainerLowest = c(from.surfaceContainerLowest, to.surfaceContainerLowest),
        surfaceContainerLow = c(from.surfaceContainerLow, to.surfaceContainerLow),
        surfaceContainer = c(from.surfaceContainer, to.surfaceContainer),
        surfaceContainerHigh = c(from.surfaceContainerHigh, to.surfaceContainerHigh),
        surfaceContainerHighest = c(from.surfaceContainerHighest, to.surfaceContainerHighest),
        primaryFixed = c(from.primaryFixed, to.primaryFixed),
        primaryFixedDim = c(from.primaryFixedDim, to.primaryFixedDim),
        onPrimaryFixed = c(from.onPrimaryFixed, to.onPrimaryFixed),
        onPrimaryFixedVariant = c(from.onPrimaryFixedVariant, to.onPrimaryFixedVariant),
        secondaryFixed = c(from.secondaryFixed, to.secondaryFixed),
        secondaryFixedDim = c(from.secondaryFixedDim, to.secondaryFixedDim),
        onSecondaryFixed = c(from.onSecondaryFixed, to.onSecondaryFixed),
        onSecondaryFixedVariant = c(from.onSecondaryFixedVariant, to.onSecondaryFixedVariant),
        tertiaryFixed = c(from.tertiaryFixed, to.tertiaryFixed),
        tertiaryFixedDim = c(from.tertiaryFixedDim, to.tertiaryFixedDim),
        onTertiaryFixed = c(from.onTertiaryFixed, to.onTertiaryFixed),
        onTertiaryFixedVariant = c(from.onTertiaryFixedVariant, to.onTertiaryFixedVariant),
    )
}
