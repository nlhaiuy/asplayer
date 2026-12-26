package com.nlhaiuy.asplayer.ui

import com.nlhaiuy.asplayer.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.core.Text as TextRules
import androidx.compose.ui.res.stringResource

/**
 * 详情页“插画”一栏的内容：画师名字（点一下去搜）加作品里的插画缩略图（点开全屏看图）。
 * 名字和缩略图都没有时，详情页不显示这一栏。
 */
@Immutable
internal class DetailIllust(
    val names: List<String>,
    val onName: (String) -> Unit,
    val images: List<String> = emptyList(),
    /** 图片按文件夹分组（文件树分区用）；非空时按组显示，少图仍横滑。 */
    val imageGroups: List<com.nlhaiuy.asplayer.core.FileTree.ImageGroup> = emptyList(),
) {
    val imageCount: Int get() = if (imageGroups.isNotEmpty()) imageGroups.sumOf { it.urls.size } else images.size
}

/** 标题行右侧的跳转：在作品所在的网页打开。[label] 给无障碍描述，[url] 是网页地址。 */
@Immutable
internal class DetailLink(val label: String, val url: String)

/**
 * 标题下面那一行的信息，三个分区统一的字段；没有的字段就不显示。
 * 评分、时长、下载量、年龄分级、发布日期，顺序固定。
 */
@Immutable
internal class DetailMeta(
    val rating: Double = 0.0,
    val ratingCount: Long = 0,
    val durationSec: Long = 0,
    val downloads: Long = 0,
    val age: com.nlhaiuy.asplayer.core.UiText? = null,
    val release: String? = null,
) {
    val isEmpty: Boolean get() = rating <= 0 && durationSec <= 0 && downloads <= 0 && age == null && release.isNullOrEmpty()
}

/** 下载量显示：过万用“万”。 */
internal fun downloadsLabel(value: Long, wanFormat: String = "%.1f万"): String =
    if (value >= 10_000) wanFormat.format(value / 10_000.0) else value.toString()

/**
 * 信息行语义色：Radix Colors step 11（文本级）明/暗双值，色值抄自官方色板。
 * step 9 是实心背景级，作文字色浅色底对比度不足（Amber 仅 1.58:1），
 * step 11 浅色六色对白底均 ≥4.5:1、暗色对近黑底均 ≥8.9:1，故取 11 不取 9。
 * 每对 first=浅色值、second=暗色值；种子色板 step 9 表在 data/RADIX_SEED_COLORS，
 * 与此处用途不同，不共用。
 */
internal val RADIX_AMBER_11 = Color(0xFFAB6400) to Color(0xFFFFCA16)
internal val RADIX_BLUE_11 = Color(0xFF0D74CE) to Color(0xFF70B8FF)
internal val RADIX_VIOLET_11 = Color(0xFF6550B9) to Color(0xFFBAA7FF)
internal val RADIX_GREEN_11 = Color(0xFF218358) to Color(0xFF3DD68C)
internal val RADIX_ORANGE_11 = Color(0xFFCC4E00) to Color(0xFFFFA057)
internal val RADIX_RED_11 = Color(0xFFCE2C31) to Color(0xFFFF9592)

private fun Pair<Color, Color>.forDark(dark: Boolean): Color = if (dark) second else first

/** 年龄分级的颜色类别：全年龄绿、R15 橙、R18 红，其他用 tertiary。 */
internal enum class AgeTone { All, R15, R18, Other }

internal fun ageToneOf(label: String): AgeTone {
    val text = label.uppercase().replace("-", "").replace(" ", "")
    return when {
        text.contains("18") -> AgeTone.R18
        text.contains("15") -> AgeTone.R15
        text == "全年龄" || text == "ALL" || text == "GENERAL" -> AgeTone.All
        else -> AgeTone.Other
    }
}

@Composable
private fun DetailMetaRow(meta: DetailMeta) {
    if (meta.isEmpty) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        // 元信息各项语义色（Radix step 11 明/暗双值，见 RADIX_*_11）：
        // 评分 Amber、时长 Blue、下载量 Violet。审计 50 曾换主题角色，
        // 封面取色下同色系分不清，故保留独立语义色不随主题。
        // 明暗按当前配色底色判定（与 Components 同法），封面取色亦随实际底色走。
        val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
        if (meta.rating > 0) MetaItem(R.drawable.ic_star_rounded_fill1, RADIX_AMBER_11.forDark(dark), "%.1f".format(meta.rating), "(${meta.ratingCount})")
        if (meta.durationSec > 0) MetaItem(R.drawable.ic_schedule_rounded_fill0, RADIX_BLUE_11.forDark(dark), TextRules.time(meta.durationSec * 1000))
        if (meta.downloads > 0) MetaItem(R.drawable.ic_shopping_cart_rounded_fill1, RADIX_VIOLET_11.forDark(dark), downloadsLabel(meta.downloads, stringResource(R.string.work_detail_downloads_label_1)))
        meta.age?.let { ageText ->
            val label = ageText.text()
            val color = when (ageToneOf(label)) {
                AgeTone.All -> RADIX_GREEN_11.forDark(dark)
                AgeTone.R15 -> RADIX_ORANGE_11.forDark(dark)
                AgeTone.R18 -> RADIX_RED_11.forDark(dark)
                AgeTone.Other -> MaterialTheme.colorScheme.tertiary
            }
            Text(
                label,
                Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelLarge,
                color = color,
            )
        }
        meta.release?.takeIf { it.isNotEmpty() }?.let {
            Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MetaItem(icon: Int, tint: Color, text: String, suffix: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(painterResource(icon), null, Modifier.size(16.dp), tint = tint)
        Text(text, style = MaterialTheme.typography.labelLarge, color = tint)
        // 用半角括号：全角括号自带半个字宽的空白，会让这一项后面的间距显得更大
        if (suffix != null) Text(suffix, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * 三个分区（本地、ASMRONE、JPASMR/ASMR18）共用的作品详情页。
 * 页面骨架和区块顺序只有一份：
 * 封面 → 标题（右侧跳转）→ 信息行 → 播放 → 操作图标行 → 社团 | 声优 → 系列 → 其他语言 → 标签 → 插画 → 正文。
 * 顶栏只有返回和标题；收藏、标记、菜单等操作图标都在播放按钮下面一行。
 * 各分区只提供自己的数据、点击动作，以及各自不同的 [body]（曲目、章节、文件夹等）。
 *
 * @param topTitle 顶栏标题（编号或站点名）
 * @param partitionKey 这部作品所在分区的 key（local/asmr/jp/a18/jasmr/emoe），顶栏右上显示图标+分区名；
 * 跨站跳转进来的详情传目标站的 key，不是出发分区
 * @param onOpenPartition 点顶栏右上分区图标+名：跳到该分区根部
 * @param coverKey 与列表卡片同一个封面标识，共享元素转场用
 * @param coverPlaceholder 封面还没加载完时先显示的图
 * @param link 标题行右侧的跳转（在网页打开）；没有就不显示
 * @param meta 标题下面的信息行
 * @param playEnabled 能否播放（详情还没回来或没有音频时为否）
 * @param actions 播放按钮下面一行的操作图标（收藏、标记等），靠左排
 * @param moreAction 操作行最右边的“更多”，与左侧操作之间留空
 * @param people 社团、声优，以及只有一部作品的系列
 * @param series 系列作品一栏（作品资料里有系列才有）
 * @param editions 其他语言版本
 * @param listState 滚动状态；各分区都按目的地 saveable 保存，返回时恢复位置
 * @param body 详情下方的内容：目录、曲目、章节、图片、台本等
 */
@Composable
internal fun WorkDetailPage(
    topTitle: String,
    partitionKey: String,
    onOpenPartition: (String) -> Unit,
    onBack: () -> Unit,
    cover: String?,
    coverKey: String,
    title: String,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    coverPlaceholder: String? = cover,
    coverFallbacks: List<String> = emptyList(),
    link: DetailLink? = null,
    meta: DetailMeta = DetailMeta(),
    playEnabled: Boolean = true,
    actions: @Composable () -> Unit = {},
    moreAction: (@Composable () -> Unit)? = null,
    people: List<DetailChip> = emptyList(),
    series: @Composable () -> Unit = {},
    editions: List<DetailChip> = emptyList(),
    tags: List<DetailChip> = emptyList(),
    illust: DetailIllust? = null,
    listState: LazyListState = rememberLazyListState(),
    onRefresh: (() -> Unit)? = null,
    refreshing: Boolean = false,
    body: LazyListScope.() -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    Page(
        topTitle,
        onBack = onBack,
        // 详情 RJ 号标题大一档 20/26，与页面分区标题同档
        titleStyle = pageTitleStyle(large = true),
        // 顶栏右上：当前分区图标+名，点按跳该分区根部。标题 weight 省略让位，分区名不截断
        actions = { PartitionBadge(partitionKey) { onOpenPartition(partitionKey) } },
        onRefresh = onRefresh,
        refreshing = refreshing,
        listState = listState,
    ) {
        item(key = "detail-cover", contentType = "detail-cover") {
            val galleryHost = LocalGalleryHost.current
            val coverOwner = "cover-$coverKey"
            DetailCover(
                cover, coverKey, modifier.fillMaxWidth().padding(top = 4.dp),
                placeholder = coverPlaceholder, fallbacks = coverFallbacks,
                viewerOpen = galleryHost?.isViewerOpen(coverOwner) == true,
                viewerIndex = 0,
                sharedOwner = coverOwner,
                onClick = if (cover != null) { shown, aspectRatio ->
                    // 查看器单图就是详情正在显示的那张（兜底图也一样）；
                    // 打开同步写宿主单状态，源端与查看器端同帧翻转
                    if (galleryHost != null && galleryHost.viewer == null) {
                        val first = shown ?: cover
                        // 封面单张：兜底图不是序列，不翻页、不并入插画
                        galleryHost.openViewer(
                            GalleryViewerState(
                                owner = coverOwner,
                                index = 0,
                                urls = listOf(first),
                                sourceCorner = 20.dp,
                                aspectRatio = aspectRatio,
                            ),
                        )
                    }
                } else null,
            )
        }
        item(key = "detail-head", contentType = "detail-head") {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailTitleRow(title, coverKey) {
                    if (link != null) {
                        IconButton({ runCatching { uriHandler.openUri(link.url) } }, IconButtonDefaults.shapes(), Modifier.size(32.dp)) {
                            Icon(painterResource(R.drawable.ic_open_in_new_rounded_fill1_automirrored), link.label, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                DetailMetaRow(meta)
                DetailPlayButton(enabled = playEnabled, onClick = onPlay)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FlowRow(
                        Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) { actions() }
                    moreAction?.invoke()
                }
                DetailChipsSection(stringResource(R.string.work_detail_covers_1), people)
                series()
                DetailChipsSection(stringResource(R.string.work_detail_covers_2), editions)
                DetailChipsSection(stringResource(DetailTitles.TAG_RES), tags)
                if (illust != null && (illust.names.isNotEmpty() || illust.imageCount > 0)) {
                    val galleryHost = LocalGalleryHost.current
                    val illustOwner = "illust-$coverKey"
                    IllustSection(stringResource(DetailTitles.ILLUST_RES).let { if (illust.imageCount == 0) it else "$it · ${illust.imageCount}" }, illust.names, illust.onName) {
                        if (illust.imageGroups.isNotEmpty()) {
                            ImageGroupsSection(illust.imageGroups)
                        } else if (illust.images.isNotEmpty()) {
                            ImageStrip(
                                illust.images,
                                viewerOpen = galleryHost?.isViewerOpen(illustOwner) == true,
                                sharedOwner = illustOwner,
                            ) { index, aspectRatio ->
                                if (galleryHost != null && galleryHost.viewer == null) {
                                    galleryHost.openViewer(
                                        GalleryViewerState(
                                            owner = illustOwner,
                                            index = index,
                                            urls = illust.images,
                                            sourceCorner = 12.dp,
                                            aspectRatio = aspectRatio,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        body()
    }
}

/**
 * 详情顶栏右上的当前分区：分区菜单同一套图标（[sourceIcon]）+ 单一来源分区名（[sourceLabel]），
 * 整块可点，跳到该分区根部。文字 [pageTitleStyle] 18/24 Regular 400，颜色与 RJ 号标题一致（onSurface 正文色）；
 * 图标 20dp 同标题行跳转图标，无底色；触摸目标补足 48dp 高，右内边距 8dp 加顶栏行自带的
 * 8dp，文字右缘与页面 16dp 边距对齐。
 */
@Composable
private fun PartitionBadge(partitionKey: String, onClick: () -> Unit) {
    val label = sourceLabel(partitionKey)
    val badgeDescription = stringResource(R.string.work_detail_label_2, label)
    Row(
        Modifier.heightIn(min = 48.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClickLabel = stringResource(R.string.work_detail_label_1, label)) { onClick() }
            .semantics(mergeDescendants = true) {
                contentDescription = badgeDescription
                role = Role.Button
            }
            .padding(start = 8.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painterResource(sourceIcon(partitionKey)), null,
            Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            label,
            style = pageTitleStyle(),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}
