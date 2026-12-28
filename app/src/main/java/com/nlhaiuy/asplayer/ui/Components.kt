package com.nlhaiuy.asplayer.ui

import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.blend.Blend
import com.materialkolor.hct.Hct
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import android.os.SystemClock
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import kotlinx.coroutines.delay
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.MenuAnchorPosition
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import com.nlhaiuy.asplayer.R
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import androidx.compose.ui.graphics.FilterQuality
import com.nlhaiuy.asplayer.core.CoverResolutions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource

/** 盖在封面上的小标签：半透明弱化，不抢封面（编号左下、年龄左上、字幕右上）。 */
@Composable
fun CoverTag(text: String?, modifier: Modifier = Modifier, icon: Int? = null, description: String? = null) {
    // 封面上的标签统一高度、圆角和底色，带图标的与纯文字的一致；极淡底 + 纯白字。
    // 无障碍（审计 51）：description 非空时整标合并为一个语义节点读它
    // （如「本地字幕」，光读「本地」不知道是什么），图标本身恒装饰性 null。
    androidx.compose.foundation.layout.Row(
        modifier.height(18.dp).clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.32f))
            .then(
                if (description != null) Modifier.semantics(mergeDescendants = true) {
                    contentDescription = description
                } else Modifier,
            )
            .padding(horizontal = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(12.dp), tint = Color.White)
        if (text != null) Text(
            text,
            Modifier.padding(start = if (icon != null) 3.dp else 0.dp),
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            maxLines = 1,
        )
    }
}

/**
 * 全应用菜单统一入口（自写薄封装，名字是自起的）：容器与菜单项全是最新 M3 官方组件——
 * [DropdownMenuPopup]（官方定位/展开动画/点外与返回关闭）+ [DropdownMenuGroup]（分组容器）+
 * 动作项新版 [DropdownMenuItem]（带 shape 的重载）/ 单选项 [SelectableDropdownMenuItem]。
 * 封装只做两件官方没有的事：先收集条目再渲染，好给每项算官方
 * [MenuDefaults.itemShape] 的 index/count（条目多为条件项，调用方手数易错）；
 * 长菜单限高滚动（官方 Popup/Group 不带滚动，经典 DropdownMenu 有，保留不回退）。
 * 锚定按官方默认：锚到菜单所在的触发元素（按钮/行/卡片），Below 定位、空间不足官方自动翻转，
 * 不再锚定手指按压位置。
 * 单选选中态与分区菜单一致：选中药丸 primaryContainer 主色调，不再叠裸勾（SelectedCheck 已删）；
 * 动作项行首图标位恒定官方 LeadingIconSize，无图标留空位保文字左缘对齐。
 * 条目内容/文案/图标/功能由调用方原样传入，封装不改。
 */
internal class AppMenuScope {
    internal class Entry(
        val text: String,
        val onClick: () -> Unit,
        val icon: Int?,
        val checked: Boolean?,
        val enabled: Boolean,
    )

    internal val entries = mutableListOf<Entry>()

    /** 登记一条菜单项：动作项传 [icon]；单选项传 [checked]（选中药丸表达选中，不带图标）。 */
    fun AppMenuItem(
        text: String,
        onClick: () -> Unit,
        icon: Int? = null,
        checked: Boolean? = null,
        enabled: Boolean = true,
    ) {
        entries += Entry(text, onClick, icon, checked, enabled)
    }
}

@Composable
internal fun AppDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable AppMenuScope.() -> Unit,
) {
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        popupPositionProvider = MenuDefaults.rememberDropdownMenuPopupPositionProvider(MenuAnchorPosition.Below),
    ) {
        val entries = AppMenuScope().also { scope -> scope.content() }.entries
        // 长菜单限高滚动：上限取屏高八成（自定值，只为不溢出屏幕；短菜单不受影响）
        val maxHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.8f).dp
        DropdownMenuGroup(
            shapes = MenuDefaults.groupShape(0, 1),
            modifier = Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()),
        ) {
            entries.forEachIndexed { index, entry ->
                val shapes = MenuDefaults.itemShape(index, entries.size)
                if (entry.checked != null) {
                    SelectableDropdownMenuItem(
                        selected = entry.checked,
                        onClick = entry.onClick,
                        text = { Text(entry.text) },
                        shapes = shapes,
                        enabled = entry.enabled,
                        // 与分区菜单同一套：选中底色主色调（官方默认 tertiaryContainer 不用）
                        colors = MenuDefaults.selectableItemColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                } else {
                    DropdownMenuItem(
                        onClick = entry.onClick,
                        text = { Text(entry.text) },
                        shape = shapes.shape,
                        enabled = entry.enabled,
                        leadingIcon = {
                            if (entry.icon != null) {
                                Icon(painterResource(entry.icon), null, Modifier.size(MenuDefaults.LeadingIconSize))
                            } else {
                                Spacer(Modifier.size(MenuDefaults.LeadingIconSize))
                            }
                        },
                    )
                }
            }
        }
    }
}

/** 各类标签的源色色相（HCT 色相角），彼此隔开 90° 左右，保证主题偏灰时也分得开。 */
private fun kindHue(kind: String): Double? = when (kind) {
    "circle" -> 235.0 // 蓝
    "va" -> 340.0 // 粉
    "series" -> 45.0 // 橙
    "illust" -> 145.0 // 绿
    else -> null
}

/**
 * 社团、声优、系列、插画、标签各用一种颜色，再配一个小图标。
 *
 * 按 Material 3 的“自定义颜色”办法：每类固定一个源色色相，用 HCT 生成容器色（亮色主题亮度 90、暗色主题亮度 30），
 * 再用 [Blend.harmonize] 把色相向主题主色靠一点（最多 15°），既拉得开又跟整体配色协调。标签最多，用中性的灰。
 */
@Composable
fun kindContainer(kind: String): Color {
    val scheme = MaterialTheme.colorScheme
    val hue = kindHue(kind) ?: return scheme.surfaceContainerHighest
    val primary = scheme.primary.toArgb()
    val dark = scheme.background.luminance() < 0.5f
    return remember(hue, primary, dark) {
        val source = Hct.from(hue, 48.0, 50.0).toInt()
        val harmonized = Hct.fromInt(Blend.harmonize(source, primary))
        Color(Hct.from(harmonized.hue, 30.0, if (dark) 30.0 else 90.0).toInt())
    }
}

/** 各类标签前面的小图标；普通标签不带。 */
fun kindIcon(kind: String): Int? = when (kind) {
    "circle" -> R.drawable.ic_groups_rounded_fill1
    "va" -> R.drawable.ic_mic_rounded_fill1
    "series" -> R.drawable.ic_collections_bookmark_rounded_fill1
    "illust" -> R.drawable.ic_brush_rounded_fill1
    else -> null
}

/**
 * 封面底部文字渐变遮罩（继续收听、系列卡两行文字叠加层共用；
 * 作品卡四角是药丸小色块，不用渐变）：
 * 总高 72dp，底部黑 60%，往上渐变到透明。
 * 数值来源：Material Imagery 文字保护示例为 60% 黑渐变、暗遮罩理想
 * 20%–40% 且按环境取；WCAG 小字对比度 4.5:1 在纯白封面上要求文字处
 * 黑遮罩至少约 54%，底部文字行在此曲线下段、alpha 接近 60%，满足下限。
 * 曲线不用「线性渐变+平台」两段式：旧停靠 0.556 处斜率由 1.5%/dp
 * 突变为 0，交界形成 Mach 带暗线（真机反馈）。现按斜率梯形曲线采样
 * 多停靠点：斜率在 0–0.20 渐升、0.20–0.45 恒定、0.45–0.75 渐降到 0，
 * 0.75 起平台 60%，全程斜率连续、顶边与平台交界均无突变。
 * 常量 Brush 提顶层，逐卡重组不新建（审计 15）。
 */
internal val CoverScrimBrush = androidx.compose.ui.graphics.Brush.verticalGradient(
    0f to Color.Transparent,
    0.05f to Color.Black.copy(alpha = 0.007f),
    0.10f to Color.Black.copy(alpha = 0.030f),
    0.15f to Color.Black.copy(alpha = 0.068f),
    0.20f to Color.Black.copy(alpha = 0.120f),
    0.25f to Color.Black.copy(alpha = 0.180f),
    0.30f to Color.Black.copy(alpha = 0.240f),
    0.35f to Color.Black.copy(alpha = 0.300f),
    0.40f to Color.Black.copy(alpha = 0.360f),
    0.45f to Color.Black.copy(alpha = 0.420f),
    0.50f to Color.Black.copy(alpha = 0.475f),
    0.55f to Color.Black.copy(alpha = 0.520f),
    0.60f to Color.Black.copy(alpha = 0.555f),
    0.65f to Color.Black.copy(alpha = 0.580f),
    0.70f to Color.Black.copy(alpha = 0.595f),
    0.75f to Color.Black.copy(alpha = 0.600f),
    1f to Color.Black.copy(alpha = 0.600f),
)

/**
 * 大图（详情封面/全屏看图）统一解码框（像素）：宽 = 屏宽×密度，
 * 高 = max（屏高， 屏宽×3/4）×密度。详情封面显示框宽 ≤ 屏宽、高 ≤ 屏宽×3/4，
 * 看图显示框 = 全屏，两处显示尺寸都不超过此框，清晰度不低于各自按约束解码时；
 * 横屏时高取屏宽×3/4 也是为详情封面（横屏详情封面高上限同为屏宽×3/4）。
 * Coil 3 内存缓存键不含尺寸，靠 Precision.INEXACT（AsyncImage 默认）判定
 * 已缓存图够不够大：两处请求尺寸不同时，先解的小图对大请求不合格、要再解一遍，
 * 并发时同图两尺寸并行解码（Perfetto 实证 389+489ms）。统一请求尺寸后
 * 同键同尺寸只解一遍、共享同一缓存条目。纯逻辑，可测。
 */
internal fun largeImageDecodePx(screenWidthDp: Int, screenHeightDp: Int, density: Float): Pair<Int, Int> {
    val widthPx = ceil(screenWidthDp * density).toInt().coerceAtLeast(1)
    val heightDp = maxOf(screenHeightDp.toFloat(), screenWidthDp * 3f / 4f)
    val heightPx = ceil(heightDp * density).toInt().coerceAtLeast(1)
    return widthPx to heightPx
}

/** 当前窗口的大图解码框，详情封面与看图共用同一尺寸（见 [largeImageDecodePx]）。 */
@Composable
internal fun rememberLargeImageDecodeSize(): androidx.compose.ui.unit.IntSize {
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val (widthPx, heightPx) = largeImageDecodePx(config.screenWidthDp, config.screenHeightDp, density)
    return androidx.compose.ui.unit.IntSize(widthPx, heightPx)
}

/**
 * Coil 加载图片（本地文件、content 地址、网络封面都行），官方推荐的 Compose 图片方案。
 * crossfade 淡入；尺寸由 modifier 固定占位，加载前后不跳动。
 */
@Composable
internal fun RemoteImage(
    uri: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    crossfade: Boolean = true,
    cacheKey: String? = null,
    placeholderKey: String? = cacheKey,
    /** 解码尺寸上限（像素，方形）；缩略图传小值，避免原图整张解码进内存。 */
    decodePx: Int? = null,
    /** 解码尺寸上限（像素，矩形）；大图传统一解码框，优先于 [decodePx]。 */
    decodeSize: androidx.compose.ui.unit.IntSize? = null,
    /** 方形 Crop 缩略图覆盖式解码：Scale.FILL 使解码图两边至少盖住
     * decodePx 方格（装入式解码横图短边不足、Crop 放大出锯齿）；
     * decodePx 传格子像素 2 倍超采样（见 galleryThumbDecodePx），
     * Precision.EXACT 保证真解到该边长（INEXACT 采样取整会 undershoot
     * 且不放大），绘制过滤中档（mipmap 在 2 倍缩小时平滑细线；
     * High 双三次滚动绘制成本高、收益小，不取）。缓存键不变，
     * 形变几何不动。同键与查看器大图请求共存：查看器 INEXACT 大请求
     * 不接受缩略图小图、会再解大图并反写同键；关闭后缩略图 EXACT
     * 不接受大图、从磁盘缓存再解缩略图反写——开/关各多一次磁盘解码，
     * 无网络请求，placeholder 仍命中缩略图不闪。 */
    thumbnailCover: Boolean = false,
    /** 无障碍描述（审计 51）：卡片封面旁有标题文字、属装饰性，默认 null；
     * 详情封面/看图等图片本身是内容时由调用方给描述。 */
    description: String? = null,
    onLoaded: () -> Unit = {},
    onError: () -> Unit = {},
    /** 加载成功回调图片宽高比（解码图尺寸），查看器定 fitted 矩形用。 */
    onAspectRatio: (Float) -> Unit = {},
) {
    // 请求只随参数变化重建：逐卡重组不再新建 ImageRequest（审计 15），
    // AsyncImage 也不会因 model 换实例重走一遍请求比对
    val context = LocalContext.current
    val request = remember(context, uri, decodePx, decodeSize, thumbnailCover, crossfade, cacheKey, placeholderKey) {
        ImageRequest.Builder(context)
            .data(uri)
            .apply {
                if (decodeSize != null) size(decodeSize.width, decodeSize.height)
                else if (decodePx != null) size(decodePx, decodePx)
                if (thumbnailCover) {
                    scale(Scale.FILL)
                    precision(Precision.EXACT)
                }
            }
            .crossfade(crossfade)
            .memoryCacheKey(cacheKey)
            .placeholderMemoryCacheKey(placeholderKey)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = description,
        modifier = modifier,
        contentScale = contentScale,
        filterQuality = if (thumbnailCover) {
            FilterQuality.Medium
        } else {
            FilterQuality.Low
        },
        onSuccess = { state ->
            val image = state.result.image
            if (image.width > 0 && image.height > 0) {
                onAspectRatio(image.width.toFloat() / image.height.toFloat())
            }
            onLoaded()
        },
        onError = { onError() },
    )
}

/**
 * 作品页的封面：宽度铺满，高度按图片本身的比例；4:3 既是占位框的比例，也是最高的限制。
 * 更高的图用 Fit 完整显示，两边留出底色。
 * [placeholder] 是列表里用过的封面地址，详情图加载完之前先显示它。
 */
@Composable
internal fun DetailCover(uri: String?, coverKey: String?, modifier: Modifier = Modifier, placeholder: String? = uri, fallbacks: List<String> = emptyList(), viewerOpen: Boolean = false, viewerIndex: Int = 0, sharedOwner: String? = null, onClick: ((String?, Float?) -> Unit)? = null) {
    // 详情封面常与列表封面是不同地址（ASMR18 列表 img、详情 video poster），
    // 新地址未缓存时要联网加载；加载期间保留上一张已显示的封面垫底，
    // 新图加载完成再无缝替换，避免封面先消失几秒再出现。
    val candidates = remember(uri, fallbacks) { CoverResolutions.cache.candidates(uri, fallbacks) }
    // 卡片端已解析成功的那张先垫底：本号无封面靠兜底图显示时，详情不从头重试
    // 已失败的本号地址，转场中间不露耳机占位图
    var shown by remember {
        mutableStateOf(
            CoverResolutions.cache.resolvedFor(candidates)
                ?: placeholder?.let { CoverResolutions.cache.resolvedFor(listOf(it)) },
        )
    }
    // 封面候选依次试：本号 404（EMOE 译版）就切原版号，不等占位；
    // 起始下标跳过已知失败、直达已解析成功的那张
    var attempt by remember(uri, fallbacks) {
        mutableStateOf(CoverResolutions.cache.initialAttempt(candidates))
    }
    val current = candidates.getOrNull(attempt)
    // 与看图同一解码框：点开看图直接命中已解码的同一张，不再按全屏尺寸重解
    val decodeSize = rememberLargeImageDecodeSize()
    // 查看器打开期间封面源隐藏与查看器页面根容器共享配对；高度先记下，隐藏后外框
    // 保持原高，详情内容不塌陷上移，缩回落点不变
    var coverHeightPx by remember { mutableIntStateOf(0) }
    // 正在显示封面的宽高比，点开时传给查看器定完整显示矩形
    var coverAspectRatio by remember { mutableStateOf<Float?>(null) }
    val density = LocalDensity.current
    SharedCover(LocalSharedLocals.current, coverKey, detail = true, modifier) {
      Box(
        Modifier.fillMaxWidth().then(
            if (viewerOpen && coverHeightPx > 0) {
                Modifier.height(with(density) { coverHeightPx.toDp() })
            } else {
                Modifier
            },
        ),
      ) {
        AnimatedVisibility(
            visible = !viewerOpen,
            enter = GalleryEnterTransition,
            exit = GalleryExitTransition,
            modifier = Modifier.fillMaxWidth(),
        ) {
        Box(
            Modifier.fillMaxWidth()
                .layout { measurable, constraints ->
                    val cap = (constraints.maxWidth * 3 / 4).coerceIn(constraints.minHeight, constraints.maxHeight)
                    val placeable = measurable.measure(constraints.copy(maxHeight = cap))
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
                .gallerySharedElement(sharedOwner, viewerIndex, this@AnimatedVisibility, corner = 20.dp)
                .onSizeChanged { coverHeightPx = it.height }
                // 点击挂在共享元素内容里面：挂在外层 Box 时共享覆盖层会挡住点按
                // （ASMRONE 详情封面点不开），回调带当前已显示的那张图给查看器
                .then(if (onClick != null) Modifier.clickable { onClick(shown ?: current, coverAspectRatio) } else Modifier)
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (shown == null) {
                Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f), Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_headphones_rounded_fill1), null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            val under = shown
            if (under != null && under != current) {
                RemoteImage(
                    under,
                    Modifier.fillMaxWidth(),
                    contentScale = ContentScale.Fit,
                    crossfade = false,
                    cacheKey = under,
                    decodeSize = decodeSize,
                    description = stringResource(R.string.components_under_1),
                    onAspectRatio = { if (shown == under) coverAspectRatio = it },
                )
            }
            if (current != null) {
                RemoteImage(
                    current,
                    Modifier.fillMaxWidth(),
                    contentScale = ContentScale.Fit,
                    crossfade = false,
                    cacheKey = current,
                    decodeSize = decodeSize,
                    description = stringResource(R.string.components_under_1),
                    placeholderKey = shown ?: placeholder,
                    onAspectRatio = { coverAspectRatio = it },
                    onLoaded = {
                        CoverResolutions.cache.recordSuccess(candidates, current)
                        shown = current
                    },
                    onError = {
                        CoverResolutions.cache.recordFailure(current)
                        attempt++
                    },
                    // 候选全失败就继续显示上一张（或占位），不清空
                )
            }
        }
        }
      }
    }
}

/** 大小由 modifier 决定；没有封面或图片损坏时显示耳机图标。 */
@Composable
fun Cover(uri: String?, modifier: Modifier, corner: Dp = 16.dp, scale: ContentScale = ContentScale.Crop, fallbacks: List<String> = emptyList(), crossfade: Boolean = true) {
    val candidates = remember(uri, fallbacks) { CoverResolutions.cache.candidates(uri, fallbacks) }
    // 返回列表时卡片可能重组：直达已解析成功的那张，不重试已失败地址、不闪占位
    var attempt by remember(uri, fallbacks) {
        mutableStateOf(CoverResolutions.cache.initialAttempt(candidates))
    }
    val current = candidates.getOrNull(attempt)
    // 占位图标只在图还没加载成功时组合/绘制：成功后撤掉，不再常驻图下 overdraw（审计 15）
    var loadedFor by remember(current) { mutableStateOf<String?>(null) }
    Box(
        modifier.clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (current == null || loadedFor != current) {
            Icon(
                painterResource(R.drawable.ic_headphones_rounded_fill1),
                null,
                Modifier.fillMaxSize(0.42f),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        if (current != null) {
            RemoteImage(
                current,
                Modifier.fillMaxSize(),
                contentScale = scale,
                crossfade = crossfade,
                cacheKey = current,
                onLoaded = {
                    CoverResolutions.cache.recordSuccess(candidates, current)
                    loadedFor = current
                },
                onError = {
                    CoverResolutions.cache.recordFailure(current)
                    attempt++
                },
            )
        }
    }
}


/**
 * 作品卡片（Material 3 filled card（Card）官方做法）：封面贴顶 4:3，标签叠在封面上，
 * 文字区水平 16dp、垂直 12dp；标题 titleMedium 两行、副标题 bodyMedium 一行，
 * minLines 固定行数使同排卡片等高。本地、ASMRONE、网页站点三处列表共用。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun WorkCard(
    cover: String?,
    title: String,
    subtitle: String,
    coverKey: String? = null,
    coverFallbacks: List<String> = emptyList(),
    onLongClick: (() -> Unit)? = null,
    trailingSubtitle: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    coverOverlay: @Composable BoxScope.() -> Unit = {},
) {
    // 每卡只读一次静态持有者 local（审计 16），三处共享修饰符共用同一持有者
    val sharedLocals = LocalSharedLocals.current
    val origins = sharedLocals?.origins
    val ifResumed = rememberIfResumed()
    val pageId = sharedLocals?.pageIdState?.value ?: ""
    val click = {
        ifResumed {
            if (coverKey != null) origins?.set(coverKey, pageId)
            onClick()
        }
    }
    val cardModifier = modifier.sharedContainer(sharedLocals, coverKey, detail = false)
    val cardColors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    )
    if (onLongClick == null) Card(
        onClick = click,
        modifier = cardModifier,
        shape = RoundedCornerShape(12.dp),
        colors = cardColors,
    ) { WorkCardContent(sharedLocals, cover, coverFallbacks, coverKey, title, subtitle, trailingSubtitle, coverOverlay) }
    else Card(
        modifier = cardModifier.combinedClickable(onClick = click, onLongClick = onLongClick),
        shape = RoundedCornerShape(12.dp),
        colors = cardColors,
    ) { WorkCardContent(sharedLocals, cover, coverFallbacks, coverKey, title, subtitle, trailingSubtitle, coverOverlay) }
}

@Composable
private fun WorkCardContent(
    sharedLocals: SharedLocals?,
    cover: String?,
    coverFallbacks: List<String>,
    coverKey: String?,
    title: String,
    subtitle: String,
    trailingSubtitle: String?,
    coverOverlay: @Composable BoxScope.() -> Unit,
) {
        SharedCover(sharedLocals, coverKey, detail = false, Modifier.fillMaxWidth().aspectRatio(4f / 3f)) {
            // 标签和封面在同一个共享元素里，随封面一起形变
            Box(Modifier.fillMaxSize()) {
                Cover(cover, Modifier.fillMaxSize(), corner = 0.dp, fallbacks = coverFallbacks, crossfade = false)
                coverOverlay()
            }
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
            Text(
                title,
                Modifier.sharedTitle(sharedLocals, coverKey, detail = false),
                style = MaterialTheme.typography.titleSmall,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            // 社团在左、声优在右同一行；无声优时不留空位，社团占满整行
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    subtitle,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    minLines = 1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                trailingSubtitle?.takeIf { it.isNotBlank() }?.let { voice ->
                    Text(
                        voice,
                        Modifier.padding(start = 8.dp).widthIn(max = 72.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
}

/** 音声库的来源：本地和五个在线站点（六分区）。 */
internal val SOURCES = listOf(
    "local" to com.nlhaiuy.asplayer.core.UiText.Res(com.nlhaiuy.asplayer.core.PartitionNames.LOCAL_RES),
    "asmr" to com.nlhaiuy.asplayer.core.UiText.Raw(com.nlhaiuy.asplayer.core.PartitionNames.ASMR),
    "jp" to com.nlhaiuy.asplayer.core.UiText.Raw(com.nlhaiuy.asplayer.core.PartitionNames.JP),
    "a18" to com.nlhaiuy.asplayer.core.UiText.Raw(com.nlhaiuy.asplayer.core.PartitionNames.A18),
    "jasmr" to com.nlhaiuy.asplayer.core.UiText.Raw(com.nlhaiuy.asplayer.core.PartitionNames.JASMR),
    "emoe" to com.nlhaiuy.asplayer.core.UiText.Raw(com.nlhaiuy.asplayer.core.PartitionNames.EMOE),
)

/** 分区图标（24dp 线性矢量，颜色由 Icon 的 tint 决定）：菜单行首使用。 */
@androidx.annotation.DrawableRes
internal fun sourceIcon(key: String): Int = when (key) {
    "local" -> R.drawable.ic_partition_local
    "asmr" -> R.drawable.ic_partition_asmr
    "jp" -> R.drawable.ic_partition_jp
    "a18" -> R.drawable.ic_partition_a18
    "jasmr" -> R.drawable.ic_partition_jasmr
    "emoe" -> R.drawable.ic_partition_emoe
    else -> R.drawable.ic_partition_local
}

/**
 * 分区菜单打开时压在整个页面上的遮罩状态：SourceTitle 写，AppRoot 里的 [MenuScrimOverlay] 画。
 * 状态读取只发生在遮罩自己的组合与绘制里，菜单开合不会让整页重组。
 */
@Stable
internal class MenuScrimState {
    var visible by mutableStateOf(false)
}

internal val LocalMenuScrim = staticCompositionLocalOf { MenuScrimState() }

/** Material 3 标准 scrim：scrim 色、32% 不透明度。 */
private const val MENU_SCRIM_ALPHA = 0.32f

/**
 * 整屏遮罩（含状态栏区域）。只画、不拦截触摸：点遮罩关菜单由菜单 Popup 的 focusable 外部点击处理，
 * 滑开模式下触摸流仍属于标题。淡入淡出用与页面转场同一条 Emphasized 减速曲线。
 */
@Composable
internal fun MenuScrimOverlay(state: MenuScrimState, modifier: Modifier = Modifier) {
    val alpha = animateFloatAsState(
        targetValue = if (state.visible) MENU_SCRIM_ALPHA else 0f,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = if (state.visible) MENU_EXPAND_MS else MENU_SCRIM_FADE_OUT_MS,
            easing = EmphasizedEnd,
        ),
        label = "menuScrim",
    )
    val color = MaterialTheme.colorScheme.scrim
    // 透明度只在绘制阶段读取：动画逐帧只重绘，不重组
    Box(modifier.fillMaxSize().drawBehind { if (alpha.value > 0f) drawRect(color.copy(alpha = alpha.value)) })
}

/** 六分区显示名的单一来源：左上标题与选择器菜单都读这里，改名只改 SOURCES。 */
@Composable
internal fun sourceLabel(key: String): String =
    com.nlhaiuy.asplayer.core.PartitionNames.label(key)
        ?: stringResource(com.nlhaiuy.asplayer.core.PartitionNames.LOCAL_RES)

/** 切来源：ViewModel 准备状态，Navigator 操作返回栈，两边在事件发生处同步。 */
internal fun selectSource(online: com.nlhaiuy.asplayer.OnlineViewModel, navigator: Navigator, source: String) {
    online.selectSource(source)
    navigator.showTop(source)
}

/**
 * Jetsnack 的跳转检查：页面处于 RESUMED 时才执行跳转。
 * Navigation 3 在转场期间把两端页面都限制在 STARTED，正在退场的页面点不出新页面。
 */
@Composable
internal fun rememberIfResumed(): (() -> Unit) -> Unit {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return remember(lifecycle) {
        { action: () -> Unit -> if (lifecycle.currentState == Lifecycle.State.RESUMED) action() }
    }
}

/** 系列跳转自然入栈：详情目的地压入当前历史栈（不切分区），返回逐层弹回原详情。 */
internal fun openSeriesHit(
    online: com.nlhaiuy.asplayer.OnlineViewModel,
    navigator: Navigator,
    hit: com.nlhaiuy.asplayer.data.SeriesHit,
) {
    online.openSeriesHit(hit) {
        hit.work?.let { navigator.openOnlineWork(it.id) }
        hit.post?.let { navigator.openSiteWork(hit.siteKey, it.key) }
    }
}

internal fun openSeries(
    online: com.nlhaiuy.asplayer.OnlineViewModel,
    navigator: Navigator,
    code: String,
    fromCode: String,
    origins: MutableMap<String, String>? = null,
    pageId: String? = null,
    retry: Boolean = false,
) {
    online.openSeriesWork(code, fromCode, retry) { hit ->
        // 预查未命中就点按时，系列卡点按处还不知道落点 key、没记 origin；
        // 查找回来、入栈前在这里补记，目标详情才与系列卡同 origin 配对。
        if (origins != null && pageId != null) {
            val key = hit.work?.let { onlineCoverKey(it.id) }
                ?: hit.post?.let { siteCoverKey(hit.siteKey, it.key) }
            if (key != null) origins[key] = pageId
        }
        hit.work?.let { navigator.openOnlineWork(it.id) }
        hit.post?.let { navigator.openSiteWork(hit.siteKey, it.key) }
    }
}

/**
 * 左上角的标题：点一下弹出分区菜单。菜单完全用 Material 3 官方组件：DropdownMenuPopup（位置、展开动画、
 * 外部点击与返回关闭）、DropdownMenuGroup（容器与形状）、SelectableDropdownMenuItem（选中样式）。
 * 整行（到右边的按钮为止）都是触发区域。菜单打开期间整个页面压一层 scrim，
 * 标题右侧的箭头在展开时变成相对的两个箭头作为展开提示。
 */
@Composable
private fun SourceTitle(title: String, online: com.nlhaiuy.asplayer.OnlineViewModel, navigator: Navigator, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    // 菜单存在期间，整个页面压一层 scrim；标题离开组合时一并撤掉
    val scrim = LocalMenuScrim.current
    if (menu) DisposableEffect(Unit) {
        scrim.visible = true
        onDispose { scrim.visible = false }
    }
    val menuStateLabel = stringResource(if (menu) R.string.components_menu_width_1 else R.string.components_menu_width_2)
    // 菜单与标题的选中区域（点击区域）同宽、同左缘：触发区宽度由
    // onSizeChanged 持有（审计 20 代替 BoxWithConstraints 子组合），只在
    // 尺寸变化时失效；菜单只能在布局后点开，打开时宽度必已定。
    val titleDensity = androidx.compose.ui.platform.LocalDensity.current
    var menuWidth by remember { mutableStateOf(0.dp) }
    Box(
        modifier.fillMaxHeight().onSizeChanged {
            menuWidth = with(titleDensity) { it.width.toDp() }
        },
    ) {
        Box(
            Modifier.fillMaxSize()
                .semantics { stateDescription = menuStateLabel }
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(28.dp))
                .clickable(onClickLabel = stringResource(R.string.components_menu_width_3)) { menu = true },
            contentAlignment = Alignment.CenterStart,
        ) {
        Row(Modifier.padding(start = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f, fill = false), style = pageTitleStyle(large = true), maxLines = 1, overflow = TextOverflow.Ellipsis)
            // 展开提示：上下两个箭头，菜单展开时变成相对的两个箭头，淡入淡出切换
            Crossfade(
                targetState = menu,
                animationSpec = androidx.compose.animation.core.tween(MENU_EXPAND_MS, easing = EmphasizedEnd),
                label = "titleArrows",
            ) { open ->
                Icon(
                    painterResource(if (open) R.drawable.ic_unfold_less_rounded_fill1 else R.drawable.ic_unfold_more_rounded_fill1),
                    stringResource(R.string.components_menu_width_3), Modifier.padding(start = 4.dp).size(22.dp), tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        val widthModifier = Modifier.width(menuWidth)
        DropdownMenuPopup(expanded = menu, onDismissRequest = { menu = false }, modifier = widthModifier) {
            DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, 1), modifier = widthModifier) {
                SourceMenuItems(online, menuWidth) { key -> menu = false; selectSource(online, navigator, key) }
            }
        }
        }
    }
}

/** 菜单项里图标与文字的间距。 */
private val SourceItemGap = 12.dp
private val SourceItemIconSize = 24.dp

/**
 * 菜单里的分区项：行首分区图标，当前站点用官方的选中样式。点选时给一下 LongPress 确认震动。
 * 只在菜单展开时才组合。
 *
 * 内容整块居中、块内左对齐：块宽 = 图标 + 间距 + 最宽的分区名，所有项用同一个左内边距把这一块推到菜单水平居中，
 * 所以各项的图标与文字左缘彼此对齐；选中底色仍铺满整行。
 */
@Composable
private fun ColumnScope.SourceMenuItems(
    online: com.nlhaiuy.asplayer.OnlineViewModel,
    menuWidth: Dp,
    onPick: (String) -> Unit,
) {
    val state by online.uiState.collectAsStateWithLifecycle()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val labelStyle = pageTitleStyle()
    val defaults = MenuDefaults.DropdownMenuSelectableItemContentPadding
    val sourceLabels = SOURCES.map { it.second.text() }
    val contentPadding = remember(menuWidth, labelStyle, density, direction, defaults, sourceLabels) {
        val textWidth = with(density) { sourceLabels.maxOf { measurer.measure(it, labelStyle).size.width }.toDp() }
        val block = SourceItemIconSize + SourceItemGap + textWidth
        val group = MenuDefaults.DropdownMenuGroupContentPadding
        val rowWidth = menuWidth - group.calculateStartPadding(direction) - group.calculateEndPadding(direction)
        val start = ((rowWidth - block) / 2).coerceAtLeast(defaults.calculateStartPadding(direction))
        PaddingValues(
            start = start,
            top = defaults.calculateTopPadding(),
            end = defaults.calculateEndPadding(direction),
            bottom = defaults.calculateBottomPadding(),
        )
    }
    SOURCES.forEachIndexed { index, (key, label) ->
        val selected = key == state.currentSource
        SelectableDropdownMenuItem(
            selected = selected,
            onClick = {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                onPick(key)
            },
            text = { Text(label.text(), style = labelStyle) },
            shapes = MenuDefaults.itemShape(index, SOURCES.size),
            // 选中底色用主色调（官方默认是 tertiaryContainer）：容器 primaryContainer、文字与图标 onPrimaryContainer
            colors = MenuDefaults.selectableItemColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
            leadingIcon = { Icon(painterResource(sourceIcon(key)), null, Modifier.size(SourceItemIconSize)) },
            horizontalArrangement = Arrangement.spacedBy(SourceItemGap),
            contentPadding = contentPadding,
        )
    }
}

/** 顶部色块：状态栏、官方 TopAppBar 标题行以及可选的附加内容（below 区自写，官方无此槽位）。 */
@Composable
internal fun Header(
    title: String,
    onBack: (() -> Unit)? = null,
    titleStyle: androidx.compose.ui.text.TextStyle? = null,
    actions: @Composable RowScope.() -> Unit = {},
    sources: com.nlhaiuy.asplayer.OnlineViewModel? = null,
    navigator: Navigator? = null,
    collapse: CollapsingHeaderState? = null,
    // 搜索模式（照 Sona 顶栏变身）：标题行原地变成返回箭头+无框输入框，不再在标题下展开带框搜索框
    search: (@Composable RowScope.() -> Unit)? = null,
    searching: Boolean = search != null,
    onCloseSearch: (() -> Unit)? = null,
    below: @Composable ColumnScope.() -> Unit = {},
) {
    Surface {
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            // 顶栏模式切换照 Sona：旧栏淡出缩到 0.92、新栏从 0.92 放大淡入，180ms 交叉
            androidx.compose.animation.AnimatedContent(
                targetState = searching,
                transitionSpec = {
                    val spec = androidx.compose.animation.core.tween<Float>(durationMillis = 180)
                    // 缩放原点钉右端：右端按钮（账号/标签收藏）同位置对齐交叉淡入，不错位重影
                    (androidx.compose.animation.fadeIn(spec) +
                        androidx.compose.animation.scaleIn(
                            spec, initialScale = 0.92f,
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f),
                        )) togetherWith
                        (androidx.compose.animation.fadeOut(spec) +
                            androidx.compose.animation.scaleOut(
                                spec, targetScale = 0.92f,
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f),
                            )) using
                        androidx.compose.animation.SizeTransform(clip = false)
                },
                label = "headerSearchMode",
            ) { searchingMode ->
                // 栏容器用官方 M3 TopAppBar（高 64dp 与原自写 Row 一致）；搜索变身动画、分区菜单
                // 标题整行触发、below 区（快捷卡/页签）官方无对应槽位，保留自写，见 Header 注释。
                // contentPadding 按官方测量逻辑补偿到原位置（源码核对 material3 1.6.0-alpha03）：
                // 标题 x = max(12dp, 导航钮宽) + startPadding，动作右缘 = 宽 - endPadding。
                // 返回/搜索 start=8（导航钮原位，标题文字再靠自身 4dp 内边距到原 x=60）；
                // 分区标题 start=0（标题槽 x=12、宽与原触发区一致，文字内边距 12 到 x=24）；
                // 无返回纯标题 start=12（文字 x=24）；end=8 动作右缘不变。
                TopAppBar(
                    title = {
                        when {
                            searchingMode -> Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) { search?.invoke(this) }
                            sources == null -> Text(
                                title,
                                Modifier.padding(start = if (onBack == null) 0.dp else 4.dp).copyable(title),
                                style = titleStyle ?: pageTitleStyle(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            else -> SourceTitle(title, sources, navigator!!, Modifier.fillMaxWidth().height(64.dp))
                        }
                    },
                    navigationIcon = {
                        when {
                            searchingMode -> IconButton({ onCloseSearch?.invoke() }, IconButtonDefaults.shapes()) {
                                Icon(painterResource(R.drawable.ic_arrow_back_rounded_fill1_automirrored), stringResource(R.string.components_spec_1))
                            }
                            onBack != null -> IconButton(onBack, IconButtonDefaults.shapes()) {
                                Icon(painterResource(R.drawable.ic_arrow_back_rounded_fill1_automirrored), stringResource(R.string.components_spec_2))
                            }
                        }
                    },
                    actions = { if (!searchingMode) actions() },
                    // 状态栏内边距外层 Column 已加，官方默认再加会双倍
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surface,
                    ),
                    contentPadding = PaddingValues(
                        start = if (onBack != null || searchingMode) 8.dp else if (sources != null) 0.dp else 12.dp,
                        end = 8.dp,
                    ),
                )
            }
            Column(if (collapse == null) Modifier else Modifier.collapsingHeader(collapse)) { below() }
        }
    }
}


/** 可滚动页面：固定顶栏加列表，底部自动避让悬浮播放条。 */
@Composable
internal fun Page(
    title: String,
    onBack: (() -> Unit)? = null,
    titleStyle: androidx.compose.ui.text.TextStyle? = null,
    actions: @Composable RowScope.() -> Unit = {},
    onRefresh: (() -> Unit)? = null,
    refreshing: Boolean = false,
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Header(title, onBack, titleStyle, actions)
        val list: @Composable (androidx.compose.foundation.OverscrollEffect?) -> Unit = { overscroll ->
            val basePadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = LocalBottomInset.current.value + 16.dp)
            LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                overscrollEffect = overscroll,
                contentPadding = if (overscroll != null) rememberPullFillPadding(listState, basePadding) else basePadding,
                content = content,
            )
        }
        if (onRefresh == null) list(null) else RubberBandPullToRefreshBox(refreshing, onRefresh, Modifier.fillMaxSize()) { list(it) }
    }
}

/**
 * 下拉刷新统一壳（Sona 式橡皮筋，数值照 Sona 自写）：列表拉过顶端跟手指下移，
 * 指示器挂在顶端外侧随列表露出，拉过 80dp 阈值震动、松手触发，
 * 刷新期间列表撑开停在指示器下方（上下各 12dp 间距），结束弹回。
 * 指示器 expressive ContainedLoadingIndicator，容器 primaryContainer、中心 onPrimaryContainer。
 * 折叠头顺序靠调用方在列表外层挂 expandFirstConnection：nested scroll 的 onPreScroll
 * 从内向外分发，它先于列表消费下拉量，头展开完余量才拉开橡皮筋。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RubberBandPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(androidx.compose.foundation.OverscrollEffect) -> Unit,
) {
    val overscroll = rememberRubberBandOverscroll()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val thresholdPx = with(density) { PullToRefreshDefaults.PositionalThreshold.toPx() }
    val gapPx = with(density) { 12.dp.toPx() }
    var indicatorHeightPx by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var triggered by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val latestOnRefresh by androidx.compose.runtime.rememberUpdatedState(onRefresh)
    val latestRefreshing by androidx.compose.runtime.rememberUpdatedState(isRefreshing)

    androidx.compose.runtime.DisposableEffect(overscroll, thresholdPx, gapPx) {
        val hold = object : OverscrollHold {
            override val restingStretch: Float
                get() = if (latestRefreshing || triggered) indicatorHeightPx + gapPx * 2 else 0f

            override fun onRelease(stretch: Float) {
                if (stretch >= thresholdPx && !latestRefreshing) {
                    triggered = true
                    com.nlhaiuy.asplayer.diagnostics.DebugLog.log("pull") { "松手触发刷新 stretch=${stretch.toInt()} 阈值=${thresholdPx.toInt()}" }
                    latestOnRefresh()
                } else {
                    com.nlhaiuy.asplayer.diagnostics.DebugLog.log("pull") {
                        "松手未触发 stretch=${stretch.toInt()} 阈值=${thresholdPx.toInt()} 刷新中=$latestRefreshing"
                    }
                }
            }
        }
        overscroll.startHold = hold
        onDispose { if (overscroll.startHold === hold) overscroll.startHold = null }
    }
    // 收回动画放在随组合存在的协程里：清掉 triggered 会让下面按它做 key 的效果重启，
    // 动画若跑在效果里会被当场取消，列表就停在撑开处（没有加载状态的刷新，如历史、收藏）
    val settleScope = androidx.compose.runtime.rememberCoroutineScope()
    val settle = {
        triggered = false
        settleScope.launch { overscroll.settleToRest() }
        Unit
    }
    // 刷新结束弹回；触发后刷新状态迟迟不来（无数据变化等）也不把列表一直撑着
    androidx.compose.runtime.LaunchedEffect(triggered, isRefreshing) {
        if (!triggered) return@LaunchedEffect
        if (!isRefreshing) {
            kotlinx.coroutines.delay(1200)
            if (!latestRefreshing) settle()
        }
    }
    androidx.compose.runtime.LaunchedEffect(isRefreshing) {
        if (!isRefreshing && triggered) {
            // 等一帧让 triggered 的等待逻辑先判定，避免刷新刚开始就弹回
            kotlinx.coroutines.delay(50)
            if (!latestRefreshing && triggered) settle()
        }
    }
    // 跨阈双向震动（同迷你播放器武装手感）：API 34+ 区分武装/解除，以下 CLOCK_TICK
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.LaunchedEffect(overscroll, thresholdPx) {
        var wasArmed = false
        androidx.compose.runtime.snapshotFlow {
            pullRefreshArmed(overscroll.stretch, thresholdPx, latestRefreshing, overscroll.isDragged)
        }.collect { armed ->
            if (armed != wasArmed && overscroll.isDragged) {
                view.performHapticFeedback(
                    when {
                        android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                            android.view.HapticFeedbackConstants.CLOCK_TICK
                        armed -> android.view.HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
                        else -> android.view.HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE
                    },
                )
            }
            wasArmed = armed
        }
    }

    Box(modifier.clipToBounds()) {
        content(overscroll)
        val fraction = { pullRefreshFraction(overscroll.stretch, thresholdPx) }
        run {
            Box(
                Modifier.align(Alignment.TopCenter).layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    indicatorHeightPx = placeable.height
                    layout(placeable.width, placeable.height) {
                        // 挂在列表顶端外侧：随列表下移露出，撑开时居中在空隙里；
                        // 程序触发刷新（没拉开）时贴顶显示
                        val offset = if (latestRefreshing && overscroll.stretch <= 0f) {
                            gapPx
                        } else {
                            overscroll.stretch - gapPx - placeable.height
                        }
                        placeable.place(0, offset.roundToInt())
                    }
                },
            ) {
                val containerColor = MaterialTheme.colorScheme.primaryContainer
                val indicatorColor = MaterialTheme.colorScheme.onPrimaryContainer
                val size = Modifier.size(LoadingIndicatorDefaults.ContainerWidth, LoadingIndicatorDefaults.ContainerHeight)
                androidx.compose.animation.Crossfade(
                    // 触发后到收回前一直转圈：没有加载状态的刷新（重读本地历史）也有反馈
                    targetState = isRefreshing || triggered,
                    animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                ) { refreshing ->
                    if (refreshing) {
                        AppLoadingIndicator(size)
                    } else {
                        ContainedLoadingIndicator(
                            progress = fraction,
                            modifier = size.drawWithContent {
                                val f = fraction()
                                if (f > 1f) rotate(-(f - 1f) * 180f) { this@drawWithContent.drawContent() } else drawContent()
                            },
                            containerColor = containerColor,
                            indicatorColor = indicatorColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun Hint(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(32.dp),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
internal fun SectionTitle(text: String, top: Dp = 16.dp, bottom: Dp = 8.dp, start: Dp = 4.dp) {
    Text(
        text,
        Modifier.padding(top = top, bottom = bottom, start = start),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
internal fun Section(title: String?, content: @Composable () -> Unit) {
    Column {
        // title 为 null 时不画组标题（页标题已说明，如字幕包明细表）
        if (title != null) SectionTitle(title)
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) { content() }
        }
    }
}

/** 标题、说明加右侧控件；整行可点时传 [onClick]。 */
@Composable
internal fun SettingRow(
    label: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    enabled: Boolean = true,
    padding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .heightIn(min = 52.dp)
            .padding(horizontal = padding, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp).alpha(if (enabled) 1f else 0.4f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}

@Composable
internal fun SwitchRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    detail: String? = null,
    padding: Dp = 16.dp,
    onChange: (Boolean) -> Unit,
) {
    SettingRow(label, detail = detail, enabled = enabled, padding = padding, onClick = { onChange(!checked) }) {
        Switch(checked, onChange, enabled = enabled)
    }
}

/** 显示当前值，点按后从菜单里选。 */
@Composable
internal fun <T> PickRow(
    label: String,
    options: List<T>,
    selected: T,
    text: @Composable (T) -> String,
    padding: Dp = 16.dp,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    SettingRow(label, padding = padding, onClick = { open = true }) {
        Box {
            Text(text(selected), color = MaterialTheme.colorScheme.primary)
            AppDropdownMenu(open, { open = false }) {
                options.forEach { option ->
                    AppMenuItem(text(option), { onSelect(option); open = false }, checked = option == selected)
                }
            }
        }
    }
}

/**
 * 设置单选行：官方 M3 Expressive 连接式按钮组（Connected button group，
 * 官方已明确用它替代分段按钮 SegmentedButton）。按官方配方：Row 等分 +
 * [ButtonGroupDefaults] 连接形状 + ToggleButton 官方高/内边距，
 * 单选语义 selectableGroup + Role.RadioButton。无手写底轨、无自定义令牌。
 * 颜色例外一处：官方未选中容器 surfaceContainer 与 Section 卡底同色，
 * 段会融进卡里看不见，故未选中容器抬一级 surfaceContainerHighest
 * （官方 surface 层级），其余走官方 token：未选中字 onSurfaceVariant、
 * 选中 primary/onPrimary。
 * 不用标准 ButtonGroup：那是动作按钮的宽度动画+溢出菜单，不是选项单选。
 */
@Composable
internal fun <T> Choices(
    label: String,
    options: List<T>,
    selected: T,
    text: @Composable (T) -> String,
    padding: Dp = 16.dp,
    onSelect: (T) -> Unit,
) {
    Column(Modifier.padding(horizontal = padding, vertical = 8.dp)) {
        Text(label, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyLarge)
        Row(
            Modifier.fillMaxWidth()
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            options.forEachIndexed { index, option ->
                ToggleButton(
                    checked = option == selected,
                    onCheckedChange = { onSelect(option) },
                    modifier = Modifier.weight(1f).semantics {
                        role = Role.RadioButton
                    },
                    shapes = when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                    colors = androidx.compose.material3.ToggleButtonDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        checkedContainerColor = MaterialTheme.colorScheme.primary,
                        checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Text(text(option), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private const val WAVE_PERIOD_SECONDS = 2.6f
private const val SONA_WAVE_PERIOD_SECONDS = 4f  // Sona SQUIGGLES_LOOP_DURATION_MILLIS=4000

/** 低频值（音量/平衡/增益）入口：转 provider 版，provider 身份恒定不重启同步。 */
@Composable
internal fun ValueSlider(
    value: Float,
    description: String,
    modifier: Modifier = Modifier,
    wavy: Boolean = false,
    sona: Boolean = false,
    activeColor: androidx.compose.ui.graphics.Color? = null,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit = {},
) {
    val valueState = rememberUpdatedState(value)
    val valueProvider = remember(valueState) { { valueState.value } }
    ValueSlider(
        valueProvider = valueProvider,
        description = description,
        modifier = modifier,
        wavy = wavy,
        sona = sona,
        activeColor = activeColor,
        onChange = onChange,
        onFinished = onFinished,
    )
}

/**
 * 滑块值向下量化到 [step] 的整数倍（step≤0 不量化）：M3 Slider 的无障碍
 * progressBarRangeInfo 直接读 SliderState.value，逐帧同步会逐帧失效 semantics、
 * 触发整树结构事件检查（Perfetto 实证播放空闲 256ms/s）。量化后 SliderState
 * 只在跨步时变化，无障碍读数按步更新（SeekBar 传整秒步长）。纯逻辑，可测。
 */
internal fun quantizeSliderValue(value: Float, step: Float): Float {
    if (step <= 0f || value.isNaN()) return value
    val clamped = value.coerceIn(0f, 1f)
    if (clamped >= 1f) return 1f
    return (floor(clamped / step) * step).coerceIn(0f, 1f)
}

/**
 * 取值 0..1 的滑块：细轨道加竖条手柄；[wavy] 时已播放部分呈波浪并流动。
 * 值以 provider 传入（审计 3）：逐帧变化的值（播放位置）只在 draw 阶段读轨道、
 * 经 snapshotFlow 同步 SliderState 供拇指 layout 读，调用方与本组件都不逐帧重组。
 * [semanticsStep] >0 时 SliderState 只同步量化值（见 [quantizeSliderValue]），
 * 拇指的逐帧位置由 draw 阶段平移补偿量化差，可见位置与拖动跟手不变；
 * 按压/拖动期间同步精确值，无障碍与手势读数不滞后。
 * 拖动接法不变：手势仍走官方 Slider 的 onValueChange/onValueChangeFinished。
 */
@Composable
internal fun ValueSlider(
    valueProvider: () -> Float,
    description: String,
    modifier: Modifier = Modifier,
    wavy: Boolean = false,
    // 测试版 Sona 规格开关：正式版保持原滑块形态与动画
    sona: Boolean = false,
    activeColor: androidx.compose.ui.graphics.Color? = null,
    semanticsStep: Float = 0f,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit = {},
) {
    val slider = rememberSliderState()
    val interaction = remember { MutableInteractionSource() }
    val pressedState = interaction.collectIsPressedAsState()
    val draggedState = interaction.collectIsDraggedAsState()
    val pressed by pressedState
    val dragged by draggedState
    val thumbWidthState = animateDpAsState(if (pressed || dragged) 2.dp else 4.dp, label = "thumb")
    // 同步进 SliderState 的值：按压/拖动时精确，其余量化到 semanticsStep，
    // 使 M3 的 progressBarRangeInfo 只在跨步时失效 semantics（见 quantizeSliderValue）。
    fun syncedValue(): Float {
        val value = valueProvider()
        return if (pressedState.value || draggedState.value) value
        else quantizeSliderValue(value, semanticsStep)
    }
    // 首帧/偶发重组时同步一次，拇指首帧不落 0；SideEffect 内读不登记组合期依赖。
    // 持续变化由 snapshotFlow 同步：量化后只在跨步/拖动时发射，不逐帧失效 semantics。
    SideEffect { slider.value = syncedValue() }
    LaunchedEffect(valueProvider, semanticsStep) {
        snapshotFlow { syncedValue() }.collect { value ->
            if (slider.value != value) slider.value = value
        }
    }
    // 轨道宽只供拇指补偿在 draw 阶段读：普通持有者，onSizeChanged 写它不触发重组
    val trackWidthPx = remember { intArrayOf(0) }
    val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
    // 拇指补偿：M3 按 SliderState（量化值）放拇指，draw 阶段按逐帧精确值与量化值
    // 之差平移补回，拇指中心与轨道绘制的精确位置逐帧对齐（行程 = 轨道宽 − 拇指宽 4dp，
    // 与 track 内 inset=2dp 的中心公式同一几何；RTL 镜像取反）。
    val thumbCompensation = if (semanticsStep > 0f) Modifier.graphicsLayer {
        val travel = (trackWidthPx[0] - 4.dp.toPx()).coerceAtLeast(0f)
        val delta = (valueProvider().coerceIn(0f, 1f) - slider.value)
            .coerceIn(-semanticsStep, semanticsStep)
        translationX = travel * delta *
            if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) -1f else 1f
    } else Modifier
    // Sona PlayerSliderColors：激活色为播放器 button 色，未播放段同色 alpha 0.22
    val active = activeColor ?: MaterialTheme.colorScheme.primary
    val inactive = if (sona) active.copy(alpha = 0.22f) else MaterialTheme.colorScheme.secondaryContainer
    // Sona 拖动/暂停时波浪以 spring StiffnessLow 压平（SquigglySlider）；正式版保持原动画
    val amplitudeState = animateFloatAsState(
        if (wavy) 1f else 0f,
        if (sona) androidx.compose.animation.core.spring(stiffness = androidx.compose.animation.core.Spring.StiffnessLow)
        else androidx.compose.animation.core.spring(),
        label = "wave",
    )
    var phase by remember { mutableFloatStateOf(0f) }
    // 振幅压平到 0（暂停/拖动落定）后波形是直线、相位不可见，停帧不再逐帧写 phase 重绘；
    // 振幅重新 >0 时 computedStateOf 翻转重启。偏离 Sona 相位常转，恢复时相位从冻结处续走。
    val waveActive by remember { computedStateOf { amplitudeState.value > 0f } }
    LaunchedEffect(waveActive, sona) {
        if (!waveActive) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) phase = (phase + (now - last) / ((if (sona) SONA_WAVE_PERIOD_SECONDS else WAVE_PERIOD_SECONDS) * 1_000_000_000f)) % 1f
                last = now
            }
        }
    }
    val wavePath = remember { Path() }
    val strokePx = with(androidx.compose.ui.platform.LocalDensity.current) { 4.dp.toPx() }
    val waveStroke = remember(strokePx) { Stroke(strokePx, cap = StrokeCap.Round) }
    Slider(
        state = slider,
        onValueChange = onChange,
        onValueChangeFinished = onFinished,
        modifier = modifier.semantics { contentDescription = description },
        interactionSource = interaction,
        thumb = {
            if (sona) {
                // Sona 拇指 4x20 竖条（PlayerSeekThumbSize）
                Box(Modifier.size(width = 4.dp, height = 20.dp).then(thumbCompensation).background(active, CircleShape))
            } else {
                Box(Modifier.size(width = 4.dp, height = 22.dp).then(thumbCompensation), Alignment.Center) {
                    Box(
                        Modifier.layout { measurable, constraints ->
                            // 宽度动画值在 layout 阶段读，不逐帧重组拇指
                            val w = thumbWidthState.value.roundToPx()
                            val h = 22.dp.roundToPx()
                            val placeable = measurable.measure(
                                androidx.compose.ui.unit.Constraints.fixed(w, h),
                            )
                            layout(w, h) { placeable.place(0, 0) }
                        }.background(active, CircleShape),
                    )
                }
            }
        },
        track = {
            Box(
                Modifier.fillMaxWidth().height(if (sona) 20.dp else 22.dp)
                    .onSizeChanged { trackWidthPx[0] = it.width }
                    .drawBehind {
                val amplitude = amplitudeState.value
                val stroke = strokePx
                val middle = size.height / 2
                if (sona) {
                    // Sona SquigglySlider 几何：拇指中心 2+(W-4)×fraction（拇指宽内缩），
                    // 轨道与拇指边缘留 6（中心净空 8），已播 0→中心-8、未播 中心+10→W-2，波浪起于 x=2
                    val inset = 2.dp.toPx()
                    val center = inset + (size.width - inset * 2) * valueProvider().coerceIn(0f, 1f)
                    val end = center - 8.dp.toPx()
                    if (end > inset) {
                        val height = 3.dp.toPx() * amplitude
                        val length = 28.dp.toPx()
                        val path = wavePath.apply { rewind() }
                        var at = inset
                        while (true) {
                            val y = middle + height * sin(((at - inset) / length - phase) * 2f * PI.toFloat())
                            if (at == inset) path.moveTo(at, y) else path.lineTo(at, y)
                            if (at >= end) break
                            at = (at + 2f).coerceAtMost(end)
                        }
                        drawPath(path, active, style = waveStroke)
                    }
                    val restStart = center + 10.dp.toPx()
                    if (restStart < size.width - inset) {
                        drawLine(
                            inactive, Offset(restStart, middle),
                            Offset(size.width - inset, middle), stroke, StrokeCap.Round,
                        )
                    }
                } else {
                    val gap = 9.dp.toPx()
                    val x = size.width * valueProvider().coerceIn(0f, 1f)
                    val end = x - gap
                    if (end > 0f) {
                        val height = 3.dp.toPx() * amplitude
                        val length = 28.dp.toPx()
                        val path = wavePath.apply { rewind() }
                        var at = 0f
                        while (true) {
                            val y = middle + height * sin((at / length - phase) * 2f * PI.toFloat())
                            if (at == 0f) path.moveTo(at, y) else path.lineTo(at, y)
                            if (at >= end) break
                            at = (at + 2f).coerceAtMost(end)
                        }
                        drawPath(path, active, style = waveStroke)
                    }
                    if (x + gap < size.width) {
                        drawLine(inactive, Offset(x + gap, middle), Offset(size.width, middle), stroke, StrokeCap.Round)
                    }
                }
                },
            )
        },
    )
}

/**
 * 预测返回收缩参数，照 Material3 1.5.0 BottomSheet 内置实现复刻：
 * 进度先经 CubicBezier(0.1, 0.1, 0, 1) 缓动（internal PredictiveBack），
 * 容器横向最多缩 48dp、纵向最多缩 24dp（PredictiveBackMaxScaleX/YDistance），
 * 缩放量按进度线性插值且不超过容器自身尺寸
 * （calculateSheetPredictiveBackScaleX/Y）。
 */
internal val sheetBackEasing =
    androidx.compose.animation.core.CubicBezierEasing(0.1f, 0.1f, 0f, 1f)

internal fun sheetBackScale(progress: Float, sizePx: Float, maxDistancePx: Float): Float =
    if (sizePx.isNaN() || sizePx == 0f) {
        1f
    } else {
        1f - (minOf(maxDistancePx, sizePx) * progress.coerceIn(0f, 1f)) / sizePx
    }

/**
 * 容器收缩变换原点 Y（分数）。M3 内置层在位移层内侧，原点为
 * (offset + height) / height；我们的变换层经 ModalBottomSheet modifier
 * 位于位移层外侧，要渲染到同一窗口坐标需再加一份 offset：
 * (2 * offset + height) / height。全展开 offset≈0 时为 1（底部中心）。
 */
internal fun sheetBackTransformOriginY(offsetPx: Float, heightPx: Float): Float =
    if (heightPx.isNaN() || heightPx == 0f) 1f else (2f * offsetPx + heightPx) / heightPx

/**
 * 底部弹窗共用壳（全应用所有 ModalBottomSheet 都走这里）：形状、底色、
 * 内边距、标题样式、拖拽/点外/返回关闭行为统一。
 * [scrollable] 为假时内容自己滚动（如播放队列的 LazyColumn，用 weight 占满剩余）。
 * [maxHeightFraction] 非空时内容列最高占屏高该比例（播放队列 0.5），内容短时
 * 按实际高；表单高度跟内容走，配合 skipPartiallyExpanded 打开即到内容高、
 * 无半展开停靠点，上滑拉不过限高。默认空，其他表单行为不变。
 */
@Composable
internal fun Sheet(
    title: String,
    onDismiss: () -> Unit,
    titleStyle: androidx.compose.ui.text.TextStyle? = null,
    headerActions: @Composable RowScope.() -> Unit = {},
    scrollable: Boolean = true,
    // 官方默认半展开：打开先半展开、上滑全展开；下滑/点遮罩关闭。
    // 返回直接关闭整个表单（见下方返回处理器），不走 M3 全展开先缩回半展开的默认行为。
    skipPartiallyExpanded: Boolean = false,
    maxHeightFraction: Float? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    // 新状态 API：skipPartiallyExpanded 改为 enabledValues 不含 PartiallyExpanded，
    // 其余语义（打开到半展开/全展开、拖拽、遮罩、返回）与旧 rememberModalBottomSheetState 等效；
    // 前提是 AsplayerApp 已关 deterministic 标志（见 attachBaseContext 注释）。
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = if (skipPartiallyExpanded) {
            setOf(SheetValue.Hidden, SheetValue.Expanded)
        } else {
            setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded)
        },
    )
    val maxContentHeight = maxHeightFraction?.let {
        (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * it).dp
    }
    val scope = rememberCoroutineScope()
    // 预测返回收缩跟随：照 M3 1.5.0 BottomSheet 内置参数复刻（见下方纯函数）。
    // 返回处理器被我们接管后 M3 内置进度恒为 0，收缩变换改由这里驱动。
    val backState = androidx.navigationevent.compose.rememberNavigationEventState(
        androidx.navigationevent.NavigationEventInfo.None,
    )
    val backProgress = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(backState) {
        androidx.compose.runtime.snapshotFlow { backState.transitionState }.collect { state ->
            if (state is androidx.navigationevent.NavigationEventTransitionState.InProgress) {
                val event = state.latestEvent
                backProgress.snapTo(sheetBackEasing.transform(event.progress))
            }
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // 容器收缩变换：modifier 位于 M3 位移层外侧，原点公式换算见
        // sheetBackTransformOriginY，与 M3 内置层渲染到同一窗口坐标。
        modifier = Modifier.graphicsLayer {
            val progress = backProgress.value
            if (progress > 0f && size.width > 0f && size.height > 0f) {
                val offset = runCatching { sheetState.requireOffset() }.getOrNull()
                if (offset != null && !offset.isNaN()) {
                    scaleX = sheetBackScale(progress, size.width, 48.dp.toPx())
                    scaleY = sheetBackScale(progress, size.height, 24.dp.toPx())
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(
                        0.5f,
                        sheetBackTransformOriginY(offset, size.height),
                    )
                }
            }
        },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        // 返回拦截必须在弹窗内容里注册：弹窗是独立窗口，返回分发器是
        // ComponentDialog 的；内容后于 M3 内置 PredictiveBackHandler 组合，
        // 按 navigationevent「最后组合的启用处理器优先」胜出。
        // M3 默认 settleToDismiss 在全展开时先 partialExpand 缩回半屏，
        // 这里改为 hide 直接关闭；手势取消时收缩进度弹回 0（同 M3），
        // 完成时保留收缩状态随 hide 动画滑下（同 M3 直接关闭分支）。
        androidx.navigationevent.compose.NavigationBackHandler(
            state = backState,
            isBackEnabled = true,
            onBackCancelled = {
                scope.launch { backProgress.animateTo(0f) }
            },
            onBackCompleted = {
                scope.launch { sheetState.hide() }.invokeOnCompletion {
                    if (!sheetState.isVisible) onDismiss()
                }
            },
        )
        Column(
            Modifier.fillMaxWidth()
                .then(
                    if (maxContentHeight != null) Modifier.heightIn(max = maxContentHeight)
                    else Modifier,
                )
                // 内容纵向反缩放（同 M3 contentPredictiveBackScaling）：
                // 容器纵向缩得比横向少时，内容按 scaleX/scaleY 补齐，
                // 原点顶部中心，文字不变形。
                .graphicsLayer {
                    val progress = backProgress.value
                    if (progress > 0f && size.width > 0f && size.height > 0f) {
                        val scaleX = sheetBackScale(progress, size.width, 48.dp.toPx())
                        val scaleY = sheetBackScale(progress, size.height, 24.dp.toPx())
                        this.scaleY = if (scaleY != 0f) scaleX / scaleY else 1f
                        transformOrigin =
                            androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                    }
                }
                .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                // 左右边距 16：M3 紧凑窗口边距，与全应用列表页 contentPadding 一致
                .padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = titleStyle ?: pageTitleStyle())
                headerActions()
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

/** 复制到剪贴板并提示。 */
@Composable
fun rememberCopier(): (String) -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    val copiedLabel = stringResource(R.string.components_cm_1)
    return remember(context, copiedLabel) {
        { text: String ->
            runCatching {
                val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                cm.setPrimaryClip(android.content.ClipData.newPlainText("asplayer", text))
                com.nlhaiuy.asplayer.core.AppMessages.show(copiedLabel + text.take(40))
            }
            Unit
        }
    }
}

/** 长按复制这段文字，点按不受影响。 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Modifier.copyable(text: String?): Modifier {
    val copy = rememberCopier()
    if (text.isNullOrEmpty()) return this
    return this.combinedClickable(onClick = {}, onLongClick = { copy(text) })
}

/** 按钮组里的一项：不需要溢出菜单，所以菜单内容留空。 */
internal fun androidx.compose.material3.ButtonGroupScope.item(content: @Composable () -> Unit) =
    customItem(buttonGroupContent = content, menuContent = {})

/** 按钮组里的图标按钮：按下时变宽，相邻按钮让位。 */
internal fun androidx.compose.material3.ButtonGroupScope.iconItem(onClick: () -> Unit, content: @Composable () -> Unit) =
    customItem(
        buttonGroupContent = {
            val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            IconButton(onClick, IconButtonDefaults.shapes(), Modifier.animateWidth(source), interactionSource = source) { content() }
        },
        menuContent = {},
    )

/** 按钮组里的图标开关：和 [iconItem] 同样按下变宽、邻居让位；开启时整块 secondaryContainer 底色，形状是方角。 */
internal fun androidx.compose.material3.ButtonGroupScope.toggleIconItem(
    checked: Boolean,
    description: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) = customItem(
    buttonGroupContent = {
        val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        val scheme = MaterialTheme.colorScheme
        androidx.compose.material3.IconToggleButton(
            checked = checked,
            onCheckedChange = { onClick() },
            shapes = IconButtonDefaults.toggleableShapes(),
            colors = androidx.compose.material3.IconToggleButtonColors(
                containerColor = Color.Transparent,
                contentColor = scheme.onSurfaceVariant,
                disabledContainerColor = Color.Transparent,
                disabledContentColor = scheme.onSurfaceVariant.copy(alpha = 0.38f),
                checkedContainerColor = scheme.secondaryContainer,
                checkedContentColor = scheme.onSecondaryContainer,
            ),
            interactionSource = source,
            modifier = Modifier.animateWidth(source).semantics { contentDescription = description },
        ) { content() }
    },
    menuContent = {},
)

/**
 * 连接式分段按钮（ConnectedTabs 页签用；设置单选已改官方连接式按钮组默认）：高度、内边距、字号、
 * 选中/未选中色走 [TabTokens]，与胶囊页签、FilterChip 页签同一套令牌；
 * 首尾外侧全圆角、中间小圆角是连接式按钮组的官方形状，涟漪按形状裁剪。
 */
@Composable
internal fun ConnectedToggleButton(
    label: String,
    checked: Boolean,
    index: Int,
    lastIndex: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) = ConnectedToggle(checked, index, lastIndex, modifier, onClick) {
    Text(label, maxLines = 1, style = TabTokens.labelStyle, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ConnectedToggle(
    checked: Boolean,
    index: Int,
    lastIndex: Int,
    modifier: Modifier,
    onClick: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalMinimumInteractiveComponentSize provides androidx.compose.ui.unit.Dp.Unspecified,
    ) {
        ToggleButton(
            checked = checked,
            onCheckedChange = { onClick() },
            modifier = modifier.height(TabTokens.height),
            contentPadding = PaddingValues(horizontal = TabTokens.horizontalPadding),
            shapes = when (index) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            },
            colors = androidx.compose.material3.ToggleButtonDefaults.colors(
                containerColor = TabTokens.unselectedContainer,
                contentColor = TabTokens.unselectedContent,
                checkedContainerColor = TabTokens.selectedContainer,
                checkedContentColor = TabTokens.selectedContent,
            ),
            content = content,
        )
    }
}

/** 连接式按钮组单选：一行等分，用来切换页签或排序（Material 3 里替代分段按钮）。 */
@Composable
internal fun <T> ConnectedTabs(
    options: List<Pair<T, String>>,
    isSelected: (T) -> Boolean,
    modifier: Modifier = Modifier,
    onSelect: (T) -> Unit,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { index, (key, label) ->
            ConnectedToggleButton(
                label = label,
                checked = isSelected(key),
                index = index,
                lastIndex = options.lastIndex,
                modifier = Modifier.weight(1f),
            ) { onSelect(key) }
        }
    }
}

/**
 * 右上角的账号按钮：点一下打开账号面板；按住往下拉切下一个在线站点、往上滑切上一个，
 * 图标跟着手指走，拉到一定距离立刻切换（不用等松手），新页面的图标从对应方向滑回原位。
 * 位移用状态驱动（拖动时直接跟手，松手后弹簧回位），不会卡在半路。
 */
internal fun androidx.compose.material3.ButtonGroupScope.accountItem(online: com.nlhaiuy.asplayer.OnlineViewModel, navigator: Navigator, partitionKey: String = "asmr", onClick: () -> Unit) =
    customItem(
        buttonGroupContent = {
            val state by online.uiState.collectAsStateWithLifecycle()
            val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val density = androidx.compose.ui.platform.LocalDensity.current
            val maxPx = with(density) { 40.dp.toPx() }
            val triggerPx = with(density) { 28.dp.toPx() }
            val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
            var dragged by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
            var dragging by remember { mutableStateOf(false) }
            // 刚切过来的页面：图标先在上方，随后弹下来
            var entered by remember { mutableStateOf(!online.switchEnter) }
            // entered 在首帧组合后、绘制前翻转，animateFloatAsState 已以偏移为初值
            // 组合，弹簧回位与旧 LaunchedEffect 调度等价（审计 11）
            SideEffect(Unit) {
                online.switchEnter = false
                entered = true
            }
            val offset by androidx.compose.animation.core.animateFloatAsState(
                targetValue = when {
                    !entered -> online.switchEnterDir * maxPx
                    dragging -> dragged
                    else -> 0f
                },
                animationSpec = if (dragging) androidx.compose.animation.core.snap()
                else androidx.compose.animation.core.spring(dampingRatio = 0.65f, stiffness = 300f),
                label = "accountPull",
            )
            IconButton(
                onClick,
                IconButtonDefaults.shapes(),
                Modifier.animateWidth(source).pointerInput(Unit) {
                    var fired = false
                    detectVerticalDragGestures(
                        onDragStart = { dragging = true; dragged = 0f; fired = false },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                    ) { change, dy ->
                        change.consume()
                        // 越拉越费劲：手指走得多，图标走得少（上下对称）
                        val resist = 1f - (kotlin.math.abs(dragged) / maxPx).coerceIn(0f, 1f) * 0.6f
                        dragged = (dragged + dy * resist).coerceIn(-maxPx, maxPx)
                        if (!fired && kotlin.math.abs(dragged) >= triggerPx) {
                            fired = true
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            navigator.showTop(
                                if (dragged > 0) online.switchToNextWebsite()
                                else online.switchToPreviousWebsite(),
                            )
                        }
                    }
                },
                interactionSource = source,
            ) {
                Box(
                    Modifier.graphicsLayer {
                        translationY = offset
                        val pull = kotlin.math.abs(offset) / maxPx
                        alpha = 1f - pull * 0.4f
                        scaleX = 1f + pull * 0.2f
                        scaleY = scaleX
                    },
                ) {
                    // EMOE 分区看 EMOE 登录态，其余分区看 ASMRONE 登录态
                    val loggedIn = if (partitionKey == "emoe") state.emoeAccount != null else state.account != null
                    Icon(
                        painterResource(R.drawable.ic_account_circle_rounded_fill0),
                        if (!loggedIn) stringResource(R.string.components_logged_in_1) else stringResource(R.string.components_logged_in_2),
                        tint = if (!loggedIn) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        menuContent = {},
    )

/**
 * 列表页头部右侧操作（音声库/在线/站点共用）：后台忙碌指示 + 搜索/设置/账号按钮组。
 * [busy] 只表示列表之外的后台任务（如本地获取作品资料）；列表自己的加载（首次/刷新/追加）
 * 由列表内的指示器表示（见 [ListLoad]），不要再叠一个到顶栏。
 */
@Composable
internal fun HeaderActions(
    busy: Boolean = false,
    searching: Boolean,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    online: com.nlhaiuy.asplayer.OnlineViewModel,
    navigator: Navigator,
    partitionKey: String = "asmr",
    onAccount: () -> Unit,
) {
    if (busy) AppLoadingIndicator(Modifier.size(32.dp))
    androidx.compose.material3.ButtonGroup(overflowIndicator = {}) {
        iconItem(onSearch) {
            if (searching) Icon(painterResource(R.drawable.ic_close_rounded_fill0), stringResource(R.string.components_spec_1)) else Icon(painterResource(R.drawable.ic_search_rounded_fill0), stringResource(R.string.components_header_actions_1))
        }
        iconItem(onSettings) { Icon(painterResource(R.drawable.ic_settings_rounded_fill0), stringResource(R.string.components_header_actions_2)) }
        accountItem(online, navigator, partitionKey, onAccount)
    }
}

/**
 * 秒级倒计时的当前时刻（审计 44）：定时关闭剩余时间两处共用一份实现。
 * 显示只在整秒边界变化，睡到边界再醒（[com.nlhaiuy.asplayer.core.PlaybackSchedule.countdownDelayMs]），
 * 不逐帧重组；[deadlineElapsedMs] 为 null（未设定时）时不跑循环。
 */
@Composable
internal fun rememberCountdownNowMs(deadlineElapsedMs: Long?): State<Long> {
    val nowMs = remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(deadlineElapsedMs) {
        if (deadlineElapsedMs == null) return@LaunchedEffect
        while (true) {
            nowMs.longValue = SystemClock.elapsedRealtime()
            delay(
                com.nlhaiuy.asplayer.core.PlaybackSchedule
                    .countdownDelayMs(deadlineElapsedMs - nowMs.longValue)
            )
        }
    }
    return nowMs
}

/** 作品网格列最小宽（dp）：GridCells.Adaptive 的参数，卡片封面预取尺寸也按它算。 */
internal const val WORK_GRID_MIN_CELL_DP = 156

/** 作品网格左右边距（dp，单侧）。 */
internal const val WORK_GRID_PADDING_DP = 16

/** 作品网格列间距（dp）。 */
internal const val WORK_GRID_SPACING_DP = 12

/**
 * 卡片封面实际请求像素（审计 43）：网格 Adaptive(156dp)、边距 16dp×2、
 * 列间距 12dp、封面 4:3，与 WorkGrid/WorkCardContent 的规格同一组常量算出。
 * 预取按这个尺寸解码进内存缓存，与卡片 AsyncImage 按约束解析的尺寸一致，
 * 不再按原图下载解码。纯逻辑，可测。
 */
internal fun cardCoverPx(screenWidthDp: Int, density: Float): Pair<Int, Int> {
    val available = screenWidthDp - WORK_GRID_PADDING_DP * 2
    val columns = ((available + WORK_GRID_SPACING_DP) /
        (WORK_GRID_MIN_CELL_DP + WORK_GRID_SPACING_DP)).coerceAtLeast(1)
    val cellDp = (available - (columns - 1) * WORK_GRID_SPACING_DP).toFloat() / columns
    val widthPx = (cellDp * density).toInt().coerceAtLeast(1)
    val heightPx = (cellDp * 3f / 4f * density).toInt().coerceAtLeast(1)
    return widthPx to heightPx
}

/** 作品网格统一规格（音声库/在线/站点共用）：列宽、边距、间距单一来源。 */
@Composable
internal fun WorkLazyGrid(
    state: androidx.compose.foundation.lazy.grid.LazyGridState,
    modifier: Modifier = Modifier,
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    overscrollEffect: androidx.compose.foundation.OverscrollEffect? = null,
    content: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit,
) {
    if (onRefresh != null) {
        RubberBandPullToRefreshBox(refreshing, onRefresh, modifier.fillMaxSize()) { overscroll ->
            WorkGrid(state, Modifier, overscroll, content)
        }
    } else {
        WorkGrid(state, modifier, overscrollEffect, content)
    }
}

@Composable
private fun WorkGrid(
    state: androidx.compose.foundation.lazy.grid.LazyGridState,
    modifier: Modifier = Modifier,
    overscrollEffect: androidx.compose.foundation.OverscrollEffect? = null,
    content: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit,
) {
    val basePadding = PaddingValues(
        start = WORK_GRID_PADDING_DP.dp, end = WORK_GRID_PADDING_DP.dp,
        top = 16.dp, bottom = LocalBottomInset.current.value + 16.dp,
    )
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(WORK_GRID_MIN_CELL_DP.dp),
        state = state,
        overscrollEffect = overscrollEffect,
        modifier = modifier.fillMaxSize(),
        // 下拉刷新的列表内容再少也要能滚一点，否则拿不到下拉量
        contentPadding = if (overscrollEffect != null) rememberPullFillPadding(state, basePadding) else basePadding,
        horizontalArrangement = Arrangement.spacedBy(WORK_GRID_SPACING_DP.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}

/** 空状态占位项比视口多出的高度：让列表“刚好能滚一点”，下拉到顶的余量才会交给橡皮筋刷新壳。 */
internal val EmptyFillSlack = 1.dp

/** 空状态占位项的内容高度（像素）：视口去掉内容边距。 */
internal fun emptyFillContentPx(viewportPx: Int, beforePaddingPx: Int, afterPaddingPx: Int): Int =
    (viewportPx - beforePaddingPx - afterPaddingPx).coerceAtLeast(0)

private const val EMPTY_FILL_KEY = "empty-fill"

/**
 * 列表内容整页放得下（比视口短）时，要补的底部空白（像素）；0 表示不用补。
 * 滚不动的列表拿不到下拉的手势量，刷新触发不了：补到“视口再多 [slackPx]”，列表刚好能滚一点。
 * [totalItems] 个条目全部可见才说明没有滚动余量；空状态占位项自己撑满视口，不在此补。
 */
internal fun pullFillExtraPx(
    viewportPx: Int,
    baseBottomPx: Int,
    totalItems: Int,
    visibleItems: Int,
    contentEndPx: Int,
    slackPx: Int,
): Int {
    if (totalItems == 0 || visibleItems < totalItems) return 0
    return (viewportPx - baseBottomPx - contentEndPx).coerceAtLeast(0) + slackPx
}

private fun PaddingValues.plusBottom(extra: androidx.compose.ui.unit.Dp, direction: androidx.compose.ui.unit.LayoutDirection) =
    PaddingValues.Absolute(
        left = calculateLeftPadding(direction),
        top = calculateTopPadding(),
        right = calculateRightPadding(direction),
        bottom = calculateBottomPadding() + extra,
    )

/** 网格版：在 [base] 内边距上，内容比视口短时多补一段底部空白（见 [pullFillExtraPx]）。 */
@Composable
internal fun rememberPullFillPadding(
    state: androidx.compose.foundation.lazy.grid.LazyGridState,
    base: PaddingValues,
): PaddingValues {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    val slackPx = with(density) { EmptyFillSlack.roundToPx() }
    val baseBottomPx = with(density) { base.calculateBottomPadding().roundToPx() }
    // 补白量只在列表停在顶部时重算并锁住：滚动中按可见条目位置重算会越滚补得越多，
    // 慢拖被无限滚动余量吃掉、快滑才漏进橡皮筋，正是快慢区别的来源
    var extraPx by androidx.compose.runtime.remember(state, slackPx, baseBottomPx) {
        androidx.compose.runtime.mutableIntStateOf(0)
    }
    // 是否在顶部布尔化：滚动逐帧只跑便宜判定，翻转才失效调用方，不再逐帧重组列表壳
    val atTop by androidx.compose.runtime.remember(state) {
        computedStateOf { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }
    }
    val candidatePx = androidx.compose.runtime.remember(state, slackPx, baseBottomPx) {
        computedStateOf {
            // 不在顶部直接给 0 且不读 layoutInfo：补白量本来就只在顶部采用，滚动中结果恒定不失效
            if (state.firstVisibleItemIndex != 0 || state.firstVisibleItemScrollOffset != 0) 0
            else {
                val info = state.layoutInfo
                val items = info.visibleItemsInfo
                if (items.any { it.key == EMPTY_FILL_KEY }) 0
                else pullFillExtraPx(
                    info.viewportSize.height, baseBottomPx, info.totalItemsCount, items.size,
                    items.maxOfOrNull { it.offset.y + it.size.height } ?: 0, slackPx,
                )
            }
        }
    }.value
    if (atTop) {
        androidx.compose.runtime.SideEffect { extraPx = candidatePx }
    }
    return base.plusBottom(with(density) { extraPx.toDp() }, direction)
}

/** 单列列表版。 */
@Composable
internal fun rememberPullFillPadding(
    state: androidx.compose.foundation.lazy.LazyListState,
    base: PaddingValues,
): PaddingValues {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    val slackPx = with(density) { EmptyFillSlack.roundToPx() }
    val baseBottomPx = with(density) { base.calculateBottomPadding().roundToPx() }
    // 同网格版：补白量只在顶部重算并锁住，滚动中不随可见位置增长
    var extraPx by androidx.compose.runtime.remember(state, slackPx, baseBottomPx) {
        androidx.compose.runtime.mutableIntStateOf(0)
    }
    // 同网格版：顶部判定布尔化，候选量不在顶部不读 layoutInfo
    val atTop by androidx.compose.runtime.remember(state) {
        computedStateOf { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }
    }
    val candidatePx = androidx.compose.runtime.remember(state, slackPx, baseBottomPx) {
        computedStateOf {
            if (state.firstVisibleItemIndex != 0 || state.firstVisibleItemScrollOffset != 0) 0
            else {
                val info = state.layoutInfo
                val items = info.visibleItemsInfo
                if (items.any { it.key == EMPTY_FILL_KEY }) 0
                else pullFillExtraPx(
                    info.viewportSize.height, baseBottomPx, info.totalItemsCount, items.size,
                    items.maxOfOrNull { it.offset + it.size } ?: 0, slackPx,
                )
            }
        }
    }.value
    if (atTop) {
        androidx.compose.runtime.SideEffect { extraPx = candidatePx }
    }
    return base.plusBottom(with(density) { extraPx.toDp() }, direction)
}

/** 占位项的 Column：高度 = 视口去掉内容边距，再多 [EmptyFillSlack]，内容垂直居中。 */
@Composable
private fun EmptyFill(viewportPx: Int, beforePaddingPx: Int, afterPaddingPx: Int, content: @Composable ColumnScope.() -> Unit) {
    val contentPx = emptyFillContentPx(viewportPx, beforePaddingPx, afterPaddingPx)
    val height = with(androidx.compose.ui.platform.LocalDensity.current) { contentPx.toDp() } + EmptyFillSlack
    Column(
        Modifier.fillMaxWidth().height(height),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        content = content,
    )
}

/**
 * 空状态作为网格里撑满视口的一项（再多 [EmptyFillSlack]），内容垂直居中。
 * 空网格放不满、滚不动，下拉量到不了 overscroll；多出这一点后列表可滚，
 * 到顶继续下拉的余量走和有作品时同一套橡皮筋刷新壳，空状态也能下拉刷新。
 */
internal fun androidx.compose.foundation.lazy.grid.LazyGridScope.emptyFillItem(
    state: androidx.compose.foundation.lazy.grid.LazyGridState,
    content: @Composable ColumnScope.() -> Unit,
) {
    item(
        span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) },
        key = EMPTY_FILL_KEY,
        contentType = "empty-fill",
    ) {
        val info = state.layoutInfo
        EmptyFill(info.viewportSize.height, info.beforeContentPadding, info.afterContentPadding, content)
    }
}

/** [emptyFillItem] 的单列列表版（曲目、声优、社团、标签）。 */
internal fun androidx.compose.foundation.lazy.LazyListScope.emptyFillItem(
    state: androidx.compose.foundation.lazy.LazyListState,
    content: @Composable ColumnScope.() -> Unit,
) {
    item(key = EMPTY_FILL_KEY, contentType = "empty-fill") {
        val info = state.layoutInfo
        EmptyFill(info.viewportSize.height, info.beforeContentPadding, info.afterContentPadding, content)
    }
}

/** 空状态的提示文字，可带一个操作按钮；放进 [emptyFillItem] 里。 */
@Composable
internal fun EmptyContent(
    text: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Hint(text)
    if (actionLabel != null && onAction != null) {
        androidx.compose.material3.Button(onAction, androidx.compose.material3.ButtonDefaults.shapes()) {
            Text(actionLabel)
        }
    }
}

/** 收藏切换文案单一来源。 */
@Composable
internal fun favoriteActionLabel(isFavorite: Boolean) = if (isFavorite) stringResource(R.string.playback_service_lyrics_enabled_1) else stringResource(R.string.playback_service_lyrics_enabled_2)

/** 重试按钮单一来源（实心与弹窗文字版）。 */
@Composable
internal fun RetryButton(onRetry: () -> Unit) {
    androidx.compose.material3.Button(onRetry, androidx.compose.material3.ButtonDefaults.shapes()) { Text(stringResource(R.string.common_retry)) }
}

@Composable
internal fun RetryTextButton(onRetry: () -> Unit) {
    androidx.compose.material3.TextButton(onRetry, androidx.compose.material3.ButtonDefaults.shapes()) { Text(stringResource(R.string.common_retry)) }
}

/** 加载失败 + 重试（覆盖层与网格页脚共用一套）。 */
@Composable
internal fun ErrorRetry(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Hint(message)
        RetryButton(onRetry)
    }
}
