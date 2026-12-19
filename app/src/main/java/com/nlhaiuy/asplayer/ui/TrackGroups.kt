package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.snapshots.SnapshotStateMap

/** 文件名里的格式（扩展名大写、去重）用 “/” 连起来，如 “MP3/WAV”；没有扩展名的不算。 */
internal fun formatsOf(fileNames: List<String>): String =
    fileNames.map { it.substringAfterLast('.', "").uppercase() }.filter { it.isNotEmpty() }.distinct().joinToString("/")

/**
 * 目录组的标题：路径（去掉作品目录以内的部分，斜杠显示成 “ / ”；空路径按是否视频写“视频”或“音频”）
 * 加格式（有才写）加曲目数，用 “ · ” 连接。
 *
 * @param base 作品所在的目录名：路径里它之前的部分都去掉，只显示作品目录以下（如 “mp3 / SEなし”）
 */
internal fun trackGroupTitle(path: String, count: Int, video: Boolean = false, formats: String = "", base: String? = null): String {
    val relative = if (base != null) path.substringAfter(base, path).trim('/') else path
    val name = relative.ifEmpty { if (video) "视频" else "音频" }.replace("/", " / ")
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
internal fun LazyListScope.trackGroups(groups: List<TrackGroup>, opened: SnapshotStateMap<String, Boolean>) {
    groups.forEach { group ->
        val open = !group.collapsible || opened[group.key] == true
        item(key = "group:${group.key}", contentType = "group-header") {
            DirectoryGroupHeader(group.title, open, if (group.collapsible) ({ opened[group.key] = !open }) else null, group.trailing)
        }
        if (open) group.rows(this)
    }
}
