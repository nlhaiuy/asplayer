package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.res.painterResource
import com.nlhaiuy.asplayer.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource

/**
 * 三套详情页（本地 WorkScreen、ASMRONE OnlineWorkHost、站点 SiteWorkHost）
 * 共用的组件：头部标题行、信息行、播放按钮、标签 chips、目录组头/目录行、
 * 空/错状态。数据源与加载逻辑保留各自；目录样式保持原散列 ListItem 风格，
 * 不容器化、无目录进度条。
 */

/** 详情分区标题单一来源：三套详情页共用。
 * 资源 id 不能用 const val：编译期 R 类里是占位值，const 会把占位 0 内联进
 * 调用点，链接期分配的真实 id 无从改写，运行时 getString(0) 崩溃
 * （v2.0.854 点作品卡片进详情闪退即此）。普通 val 运行时读 R 字段才是真 id。 */
internal object DetailTitles {
    @androidx.annotation.StringRes val TAG_RES: Int = R.string.kind_tag
    @androidx.annotation.StringRes val ILLUST_RES: Int = R.string.detail_components_illust_1
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Pill(
    text: String,
    color: androidx.compose.ui.graphics.Color? = null,
    dim: Boolean = false,
    /** 文字前面的小图标，见 [kindIcon]。 */
    icon: Int? = null,
    /** 长按菜单里除“复制”外的操作。 */
    actions: List<Pair<String, () -> Unit>> = emptyList(),
    /** 非空时文字后带 × 删除（已选芯片用）。 */
    onClose: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val container = color ?: kindContainer("tag")
    val copy = rememberCopier()
    var menu by remember { mutableStateOf(false) }
    // 去掉 48dp 的最小触控高度，否则每行标签之间会多出一大截空白
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Box {
            // Expressive 芯片规格：高 32dp、未选 medium 圆角（shapes() 静息形）、
            // labelLarge 文字、图标间距 4dp。Pill 含长按菜单与类型分色，官方
            // Assist/Suggestion 芯片无 shapes 重载且不支持长按，故自写对齐规格。
            Surface(
                modifier = Modifier.heightIn(min = androidx.compose.material3.AssistChipDefaults.Height),
                shape = MaterialTheme.shapes.medium,
                color = if (dim) androidx.compose.ui.graphics.Color.Transparent else container,
                contentColor = if (dim) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                else MaterialTheme.colorScheme.contentColorFor(container),
                border = if (dim) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
            ) {
                Box(
                    Modifier.combinedClickable(onClick = onClick, onLongClick = { if (actions.isEmpty()) copy(text) else menu = true })
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (icon != null) Icon(painterResource(icon), null, Modifier.size(16.dp))
                        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        if (onClose != null) {
                            Icon(
                                painterResource(R.drawable.ic_close_rounded_fill0),
                                stringResource(R.string.common_delete),
                                Modifier.size(16.dp).clickable { onClose() },
                            )
                        }
                    }
                }
            }
            AppDropdownMenu(menu, { menu = false }) {
                AppMenuItem(stringResource(R.string.crash_logs_clipboard_1), { menu = false; copy(text) }, icon = R.drawable.ic_content_copy_rounded_fill0)
                // 芯片动作按文案配图标；已生效态实心、未生效空心（取消收藏实心心、取消屏蔽 wght600 粗描边，
                // block 的 fill 轴两态字形相同故用 weight 区分），空心态描边与复制图标一致（80/960）
                actions.forEach { (label, action) ->
                    AppMenuItem(
                        label,
                        { menu = false; action() },
                        icon = when {
                            label.contains(stringResource(R.string.detail_components_menu_1)) -> R.drawable.ic_block_rounded_wght600
                            label.contains(stringResource(R.string.detail_components_menu_2)) -> R.drawable.ic_block_rounded_fill0
                            label.contains(stringResource(R.string.playback_service_lyrics_enabled_1)) -> R.drawable.ic_favorite_rounded_fill1
                            label.contains(stringResource(R.string.playback_service_lyrics_enabled_2)) -> R.drawable.ic_favorite_rounded_fill0
                            label.startsWith("DLsite") -> R.drawable.ic_public_rounded_fill0
                            else -> null
                        },
                    )
                }
            }
        }
    }
}

/** 详情页的分段：小标题加内容。 */
@Composable
internal fun DetailSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        content()
    }
}

/** “插画”一栏：标题和插画作者排在同一行，下面接 [content]（插画缩略图等）。 */
@Composable
internal fun IllustSection(title: String, names: List<String>, onName: (String) -> Unit, content: @Composable () -> Unit = {}) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.padding(end = 2.dp), style = MaterialTheme.typography.titleSmall)
            names.forEach { name -> Pill(name, kindContainer("illust"), icon = kindIcon("illust")) { onName(name) } }
        }
        content()
    }
}


/**
 * 详情头部标题行：标题占满宽度（右侧操作图标占位除外），年龄分级跟在标题
 * 文字末尾、靠到标题最后一行的右边（分级原有语义色芯片，与原信息行同形态）；
 * 末行剩余宽度不够放分级时落到下一行靠右。外部打开图标仍在标题区右
 * 外侧、与标题首行对齐。长按复制仍只复制标题。
 * 分级位置靠文本测量算末行右端，不占标题宽度、不把标题挤窄。
 */
@Composable
internal fun DetailTitleRow(title: String, age: String? = null, ageColor: Color? = null, sharedKey: String? = null, trailingWidth: Dp = 32.dp, trailing: @Composable () -> Unit = {}) {
    val titleStyle = MaterialTheme.typography.titleMedium
    val ageStyle = MaterialTheme.typography.labelLarge
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        // 右侧操作图标占位（无图标时 0，标题可用满宽）
        val iconReserve = trailingWidth
        val titleWidthDp = (maxWidth - iconReserve).coerceAtLeast(0.dp)
        val titleWidthPx = with(density) { titleWidthDp.roundToPx() }
        val layout = remember(title, titleStyle, titleWidthPx) {
            measurer.measure(
                androidx.compose.ui.text.AnnotatedString(title),
                titleStyle,
                constraints = androidx.compose.ui.unit.Constraints(maxWidth = titleWidthPx),
            )
        }
        val ageText = age?.takeIf { it.isNotEmpty() }
        val ageLayout = ageText?.let {
            remember(it, ageStyle) { measurer.measure(androidx.compose.ui.text.AnnotatedString(it), ageStyle) }
        }
        // 分级芯片左右各 6dp 内边距，容纳判断按芯片全宽算
        val ageChipWidthPx = ageLayout?.let { it.size.width + with(density) { 12.dp.roundToPx() } } ?: 0
        val gapPx = with(density) { 12.dp.roundToPx() }
        val lastLine = (layout.lineCount - 1).coerceAtLeast(0)
        val fits = ageLayout != null && ageFitsOnLastLine(
            lastLineRightPx = layout.getLineRight(lastLine),
            titleWidthPx = titleWidthPx,
            ageWidthPx = ageChipWidthPx,
            gapPx = gapPx,
        )
        val titleHeightDp = with(density) { layout.size.height.toDp() } + 2.dp
        // 芯片上下各 1dp 内边距
        val ageHeightDp = ageLayout?.let { with(density) { it.size.height.toDp() } + 2.dp } ?: 0.dp
        val contentHeight = when {
            ageLayout == null || fits -> titleHeightDp
            else -> titleHeightDp + ageHeightDp + 2.dp
        }
        // 单行标题时右侧图标（32dp）比标题高，盒高取两者大者防重叠下一行
        val boxHeight = maxOf(contentHeight, iconReserve)
        Box(Modifier.fillMaxWidth().height(boxHeight)) {
            Text(
                title,
                Modifier.width(titleWidthDp).padding(top = 2.dp)
                    .sharedTitle(LocalSharedLocals.current, sharedKey, detail = true).copyable(title),
                style = titleStyle,
            )
            if (ageText != null && ageLayout != null) {
                val chipColor = ageColor ?: MaterialTheme.colorScheme.tertiary
                val yPx = if (fits) {
                    // 与标题末行基线对齐：末行顶 + 两字号基线差，再减芯片上内边距 1dp
                    1.dp + with(density) {
                        (layout.getLineTop(lastLine) +
                            (layout.getLineBaseline(lastLine) - layout.getLineTop(lastLine)) -
                            ageLayout.firstBaseline).toDp()
                    }
                } else titleHeightDp + 2.dp
                Text(
                    ageText,
                    Modifier.align(Alignment.TopEnd)
                        .padding(end = iconReserve)
                        .offset(y = yPx.coerceAtLeast(0.dp))
                        .clip(RoundedCornerShape(6.dp))
                        .background(chipColor.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    style = ageStyle,
                    color = chipColor,
                    maxLines = 1,
                )
            }
            Box(Modifier.align(Alignment.TopEnd)) { trailing() }
        }
    }
}

/** 分级能否放进标题末行剩余宽度（末行文字右端 + 间距 + 分级芯片宽 ≤ 标题宽）。 */
internal fun ageFitsOnLastLine(
    lastLineRightPx: Float,
    titleWidthPx: Int,
    ageWidthPx: Int,
    gapPx: Int,
): Boolean = lastLineRightPx + gapPx + ageWidthPx <= titleWidthPx

/** 详情播放按钮：本地/ASMRONE 整宽，站点自适应宽，样式一致。 */
@Composable
internal fun DetailPlayButton(enabled: Boolean = true, fillWidth: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick, ButtonDefaults.shapes(),
        if (fillWidth) Modifier.fillMaxWidth().height(44.dp) else Modifier,
        enabled = enabled,
    ) {
        Icon(painterResource(R.drawable.ic_play_arrow_rounded_fill1), null, Modifier.size(20.dp))
        Text(stringResource(R.string.app_root_source_1), Modifier.padding(start = 6.dp))
    }
}

/** 详情里一个可点芯片（社团/声优/系列/标签）：[kind] 决定颜色与图标，null 是普通标签。 */
internal class DetailChip(
    val text: String,
    val kind: String? = null,
    val dim: Boolean = false,
    val actions: List<Pair<String, () -> Unit>> = emptyList(),
    val onClick: () -> Unit,
)

/** 详情芯片分段：小标题 + 自动换行的芯片行（社团|声优、标签等共用）。 */
@Composable
internal fun DetailChipsSection(title: String?, chips: List<DetailChip>) {
    if (chips.isEmpty()) return
    val row: @Composable () -> Unit = {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            chips.forEach { chip ->
                Pill(
                    chip.text,
                    chip.kind?.let { kindContainer(it) },
                    dim = chip.dim,
                    icon = chip.kind?.let { kindIcon(it) },
                    actions = chip.actions,
                ) { chip.onClick() }
            }
        }
    }
    if (title == null) row() else DetailSection(title) { row() }
}

/** 详情加载失败 + 重试（三套详情共用）。 */
@Composable
internal fun DetailErrorRetry(message: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Hint(message)
        RetryButton(onRetry)
    }
}

/** 详情空状态提示（如没有可播放的音频）。 */
@Composable
internal fun DetailEmptyHint(text: String) = Hint(text)

/** 目录组头：组名 + 曲目数 + 折叠箭头（本地文件夹、ASMRONE 文件组共用）。 */
@Composable
internal fun DirectoryGroupHeader(
    title: String,
    open: Boolean,
    onToggle: (() -> Unit)?,
    trailing: (@Composable () -> Unit)? = null,
    indent: androidx.compose.ui.unit.Dp = 0.dp,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, start = indent).clip(RoundedCornerShape(16.dp))
            .then(if (onToggle != null) Modifier.clickable { onToggle() } else Modifier)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        trailing?.invoke()
        // 不能折叠的组没有箭头
        if (onToggle != null) Icon(painterResource(if (open) R.drawable.ic_expand_less_rounded_fill1 else R.drawable.ic_expand_more_rounded_fill1), null)
    }
}

/**
 * 目录行（原散列 ListItem 风格，不容器化、无进度条）：
 * 左侧 [leading]（已听打勾/音符/序号/封面/章节时间）、标题 + 副行、
 * 右侧 [trailing]（字幕图标/菜单）。已听标题变灰由调用方传 [titleColor]。
 */
@Composable
internal fun DirectoryTrackRow(
    title: String,
    subtitle: String?,
    titleStyle: TextStyle,
    titleColor: Color,
    modifier: Modifier = Modifier,
    containerColor: Color = Color.Transparent,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    titlePadding: PaddingValues = PaddingValues(horizontal = 12.dp),
    titleMaxLines: Int = 2,
    minHeight: Dp = 60.dp,
    leading: @Composable () -> Unit,
    trailing: @Composable () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(containerColor)
            .combinedClickable(onClick = onClick, onLongClick = { onLongClick?.invoke() })
            .heightIn(min = minHeight).padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Column(Modifier.weight(1f).padding(titlePadding)) {
            Text(
                title,
                style = titleStyle,
                color = titleColor,
                maxLines = titleMaxLines,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrEmpty()) {
                Text(
                    subtitle,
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

/** 详情页操作按钮：无胶囊底色，图标加文字用主色调。状态只靠图标实心/空心区分。文案固定不随状态变，免得操作行折行。 */
@Composable
internal fun ActionPill(icon: Int, text: String, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.height(TabTokens.height)
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .semantics { role = Role.Button }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(painterResource(icon), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Text(text, style = TabTokens.labelStyle, color = MaterialTheme.colorScheme.primary)
    }
}

/** 操作行最右边的“更多”：40×32dp 纯图标按钮，无底色主色调图标，与操作行同高。 */
@Composable
internal fun MorePill(onClick: () -> Unit) {
    val moreLabel = stringResource(R.string.detail_components_more_pill_1)
    Box(
        Modifier.width(40.dp).height(TabTokens.height)
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .semantics { contentDescription = moreLabel; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_more_vert_rounded_fill1), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
    }
}
