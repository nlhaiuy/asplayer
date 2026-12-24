package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.core.FileTree
import com.nlhaiuy.asplayer.R
import androidx.compose.ui.res.stringResource

/** 文件名里的格式（扩展名大写、去重）用 “/” 连起来，如 “MP3/WAV”；没有扩展名的不算。 */
internal fun formatsOf(fileNames: List<String>): String =
    fileNames.map { it.substringAfterLast('.', "").uppercase() }.filter { it.isNotEmpty() }.distinct().joinToString("/")

/**
 * 目录组的标题：路径（去掉作品目录以内的部分，斜杠显示成 “ / ”；空路径按是否视频写“视频”或“音频”）
 * 加格式（有才写）加曲目数，用 “ · ” 连接。
 *
 * @param base 作品所在的目录名：路径里它之前的部分都去掉，只显示作品目录以下（如 “mp3 / SEなし”）
 */
internal fun trackGroupTitle(context: android.content.Context, path: String, count: Int, video: Boolean = false, formats: String = "", base: String? = null): String {
    // 拆组后缀（ · WAV）不是文件夹名，标题里的格式由 formats 写，不重复
    val clean = FileTree.stripGroupSuffix(path)
    val relative = if (base != null) clean.substringAfter(base, clean).trim('/') else clean
    val name = relative.ifEmpty { context.getString(if (video) R.string.file_video else R.string.file_audio) }.replace("/", " / ")
    return name + (if (formats.isNotEmpty()) " · $formats" else "") + " · $count"
}

/**
 * 详情页正文里的一组曲目（本地的一个文件夹、ASMRONE 的一个文件组、站点的章节）。
 *
 * @param key 组的唯一标识，折叠状态和列表项都按它区分
 * @param collapsible 能否折叠；不能折叠的组一直展开，标题上不显示折叠箭头
 * @param rows 往列表里加这一组的曲目行；展开时才调用
 */
@Immutable
internal class TrackGroup(
    val key: String,
    val title: String,
    val collapsible: Boolean = true,
    val trailing: (@androidx.compose.runtime.Composable () -> Unit)? = null,
    val rows: LazyListScope.() -> Unit,
)

/**
 * 画出一串目录组：每组一个标题，展开时接着是它的曲目行。三个分区共用。
 * [opened] 记各组是否展开，没记过的默认折叠。
 */
internal fun LazyListScope.trackGroups(
    groups: List<TrackGroup>,
    opened: SnapshotStateMap<String, Boolean>,
    indent: androidx.compose.ui.unit.Dp = 0.dp,
) {
    groups.forEach { group ->
        val open = !group.collapsible || opened[group.key] == true
        item(key = "group:${group.key}", contentType = "group-header") {
            DirectoryGroupHeader(
                group.title, open,
                if (group.collapsible) ({ opened[group.key] = !open }) else null,
                group.trailing, indent = indent,
            )
        }
        if (open) group.rows(this)
    }
}

/**
 * 是否要用两级节渲染：有节含多个版本组时才分节，全是单组节时平铺与旧版一致；
 * 只有根目录一节（如根目录混排拆成的 WAV/MP3 两组）也平铺，不套空节头。
 */
internal fun List<FileTree.Section>.sectioned(): Boolean =
    any { it.groupPaths.size >= 2 } && !(size == 1 && single().label.isEmpty())

/**
 * 按节画目录：多组节先画节头（默认折叠），展开后画节内版本组（组头缩进一级）；
 * 单组节直接画那一组，不套两层头。组标题由调用方按 [sectioned] 决定是否剥节名。
 */
internal fun LazyListScope.trackSections(
    sections: List<FileTree.Section>,
    groups: Map<String, TrackGroup>,
    opened: SnapshotStateMap<String, Boolean>,
) {
    if (!sections.sectioned()) {
        trackGroups(sections.flatMap { it.groupPaths }.mapNotNull { groups[it] }, opened)
        return
    }
    sections.forEach { section ->
        val members = section.groupPaths.mapNotNull { groups[it] }
        if (members.size <= 1) {
            trackGroups(members, opened)
        } else {
            val key = "section:${section.label}"
            val open = opened[key] == true
            item(key = key, contentType = "section-header") {
                DirectoryGroupHeader(
                    stringResource(R.string.track_groups_open_1, section.label.ifEmpty { stringResource(R.string.track_groups_name_2) }, members.size, section.trackCount),
                    open,
                    { opened[key] = !open },
                )
            }
            if (open) {
                members.forEach { group ->
                    val groupOpen = !group.collapsible || opened[group.key] == true
                    item(key = "group:${group.key}", contentType = "group-header") {
                        DirectoryGroupHeader(
                            group.title,
                            groupOpen,
                            if (group.collapsible) ({ opened[group.key] = !groupOpen }) else null,
                            group.trailing,
                            indent = 16.dp,
                        )
                    }
                    if (groupOpen) group.rows(this)
                }
            }
        }
    }
}
