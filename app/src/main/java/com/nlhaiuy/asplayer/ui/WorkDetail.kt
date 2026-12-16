package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 详情页“插画”一栏的内容：画师名字（点一下去搜）加作品里的插画缩略图（点开全屏看图）。
 * 名字和缩略图都没有时，详情页不显示这一栏。
 */
@Immutable
internal class DetailIllust(
    val names: List<String>,
    val onName: (String) -> Unit,
    val images: List<String> = emptyList(),
)

/**
 * 三个分区（本地、ASMRONE、JPASMR/ASMR18）共用的作品详情页。
 * 页面骨架和区块顺序只有一份：
 * 封面 → 标题 → 信息行 → 播放 → 附加操作 → 社团 | 声优 → 系列 → 其他语言 → 标签 → 插画 → 简介 → 正文。
 * 各分区只提供自己的数据、点击动作，以及不同的两块：[extras] 和 [body]（曲目、章节、文件夹等）。
 *
 * @param topTitle 顶栏标题（编号或站点名）
 * @param coverKey 与列表卡片同一个封面标识，共享元素转场用
 * @param coverPlaceholder 封面还没加载完时先显示的图
 * @param titleAction 标题右侧的小操作（如在网页打开）
 * @param meta 信息行（日期、时长、评分等），每区的内容不同
 * @param playEnabled 能否播放（详情还没回来或没有音频时为否）
 * @param extras 播放按钮下面的分区专属操作（本地的资料语言、ASMRONE 的账号操作）
 * @param people 社团、声优，以及只有一部作品的系列
 * @param series 系列作品一栏（作品资料里有系列才有）
 * @param editions 其他语言版本
 * @param listState 滚动状态；ASMRONE 要在返回时恢复位置，其余用默认
 * @param body 详情下方的内容：目录、曲目、章节、图片、台本等
 */
@Composable
internal fun WorkDetailPage(
    topTitle: String,
    onBack: () -> Unit,
    cover: String?,
    coverKey: String,
    title: String,
    onPlay: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
    coverPlaceholder: String? = cover,
    titleAction: @Composable () -> Unit = {},
    meta: @Composable () -> Unit = {},
    playEnabled: Boolean = true,
    extras: @Composable () -> Unit = {},
    people: List<DetailChip> = emptyList(),
    series: @Composable () -> Unit = {},
    editions: List<DetailChip> = emptyList(),
    tags: List<DetailChip> = emptyList(),
    illust: DetailIllust? = null,
    intro: String? = null,
    listState: LazyListState = rememberLazyListState(),
    onRefresh: (() -> Unit)? = null,
    refreshing: Boolean = false,
    body: LazyListScope.() -> Unit,
) {
    Page(
        topTitle,
        onBack = onBack,
        titleStyle = unifiedTitleStyle(MaterialTheme.typography.titleLarge),
        actions = actions,
        onRefresh = onRefresh,
        refreshing = refreshing,
        listState = listState,
    ) {
        item {
            DetailCover(cover, coverKey, modifier.fillMaxWidth().padding(top = 4.dp), placeholder = coverPlaceholder)
        }
        item {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailTitleRow(title, coverKey) { titleAction() }
                meta()
                DetailPlayButton(enabled = playEnabled, onClick = onPlay)
                extras()
                DetailChipsSection("社团 | 声优", people)
                series()
                DetailChipsSection("其他语言", editions)
                DetailChipsSection(DetailTitles.TAG, tags)
                if (illust != null && (illust.names.isNotEmpty() || illust.images.isNotEmpty())) {
                    var viewer by remember(coverKey) { mutableStateOf<Int?>(null) }
                    IllustSection(DetailTitles.illust(illust.images.size), illust.names, illust.onName) {
                        if (illust.images.isNotEmpty()) ImageStrip(illust.images) { viewer = it }
                    }
                    viewer?.let { ImageViewer(illust.images, it) { viewer = null } }
                }
                if (!intro.isNullOrEmpty()) {
                    var full by remember(coverKey) { mutableStateOf(false) }
                    Text(
                        intro,
                        Modifier.clickable { full = !full },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (full) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        body()
    }
}
