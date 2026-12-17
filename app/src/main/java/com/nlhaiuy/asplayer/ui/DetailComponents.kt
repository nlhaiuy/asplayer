package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 三套详情页（本地 WorkScreen、ASMRONE OnlineWorkHost、站点 SiteWorkHost）
 * 共用的组件：头部标题行、信息行、播放按钮、标签 chips、目录组头/目录行、
 * 空/错状态。数据源与加载逻辑保留各自；目录样式保持原散列 ListItem 风格，
 * 不容器化、无目录进度条。
 */

/** 详情分区标题单一来源：三套详情页共用。 */
internal object DetailTitles {
    const val TAG = "标签"
    const val ILLUST = "插画"
    fun illust(count: Int) = if (count == 0) ILLUST else "$ILLUST · $count"
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Pill(
    text: String,
    color: androidx.compose.ui.graphics.Color? = null,
    dim: Boolean = false,
    /** 文字前面的小图标，见 [kindIcon]。 */
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    /** 长按菜单里除“复制”外的操作。 */
    actions: List<Pair<String, () -> Unit>> = emptyList(),
    onClick: () -> Unit,
) {
    val container = color ?: kindContainer("tag")
    val copy = rememberCopier()
    var menu by remember { mutableStateOf(false) }
    // 去掉 48dp 的最小触控高度，否则每行标签之间会多出一大截空白
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Box {
            // 按 Material 3 的 Chip 规格：高 32dp、8dp 圆角、labelLarge 文字
            Surface(
                modifier = Modifier.heightIn(min = androidx.compose.material3.AssistChipDefaults.Height),
                shape = androidx.compose.material3.AssistChipDefaults.shape,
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (icon != null) Icon(icon, null, Modifier.size(16.dp))
                        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("复制") }, { menu = false; copy(text) })
                actions.forEach { (label, action) -> DropdownMenuItem({ Text(label) }, { menu = false; action() }) }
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
@OptIn(ExperimentalLayoutApi::class)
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


/** 详情头部标题行：标题 + 可选右侧操作（如在 DLsite 打开）。 */
@Composable
internal fun DetailTitleRow(title: String, sharedKey: String? = null, trailing: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.Top) {
        Text(title, Modifier.weight(1f).padding(top = 2.dp).sharedTitle(sharedKey, detail = true).copyable(title), style = MaterialTheme.typography.titleMedium)
        trailing()
    }
}

/** 详情播放按钮：本地/ASMRONE 整宽，站点自适应宽，样式一致。 */
@Composable
internal fun DetailPlayButton(enabled: Boolean = true, fillWidth: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick, ButtonDefaults.shapes(),
        if (fillWidth) Modifier.fillMaxWidth().height(44.dp) else Modifier,
        enabled = enabled,
    ) {
        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
        Text("播放", Modifier.padding(start = 6.dp))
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
@OptIn(ExperimentalLayoutApi::class)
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
internal fun DirectoryGroupHeader(title: String, open: Boolean, onToggle: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(16.dp))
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
        // 不能折叠的组没有箭头
        if (onToggle != null) Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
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
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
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

/** 详情页操作按钮：官方 FilterChip 样式，图标加文字，开启时带底色（收藏、标记、进度等共用）。文案固定不随状态变，免得操作行折行。 */
@Composable
internal fun ActionPill(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, active: Boolean, onClick: () -> Unit) {
    // 官方 FilterChip：开启时带勾选底色；去掉 48dp 最小触控高度，行与行之间不再多出空白
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalMinimumInteractiveComponentSize provides androidx.compose.ui.unit.Dp.Unspecified,
    ) {
        androidx.compose.material3.FilterChip(
            selected = active,
            onClick = onClick,
            label = { Text(text, style = TabTokens.labelStyle) },
            modifier = Modifier.height(TabTokens.height),
            shape = TabTokens.shape,
            colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                containerColor = TabTokens.unselectedContainer,
                labelColor = TabTokens.unselectedContent,
                selectedContainerColor = TabTokens.selectedContainer,
                selectedLabelColor = TabTokens.selectedContent,
            ),
            border = null,
            leadingIcon = { Icon(icon, null, Modifier.size(androidx.compose.material3.FilterChipDefaults.IconSize)) },
        )
    }
}

/** 操作行最右边的“更多”：只留三点图标，与 ActionPill 同高同形，省宽度防折行。 */
@Composable
internal fun MorePill(onClick: () -> Unit) {
    CompositionLocalProvider(
        LocalMinimumInteractiveComponentSize provides androidx.compose.ui.unit.Dp.Unspecified,
    ) {
        androidx.compose.material3.FilterChip(
            selected = false,
            onClick = onClick,
            label = {},
            modifier = Modifier.height(TabTokens.height)
                .semantics { contentDescription = "更多" },
            shape = TabTokens.shape,
            colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                containerColor = TabTokens.unselectedContainer,
                labelColor = TabTokens.unselectedContent,
                selectedContainerColor = TabTokens.selectedContainer,
                selectedLabelColor = TabTokens.selectedContent,
            ),
            border = null,
            leadingIcon = {
                Icon(
                    Icons.Rounded.MoreVert,
                    null,
                    Modifier.size(androidx.compose.material3.FilterChipDefaults.IconSize),
                )
            },
        )
    }
}
