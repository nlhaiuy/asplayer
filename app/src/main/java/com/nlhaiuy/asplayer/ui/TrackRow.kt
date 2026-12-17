package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** 曲目此刻的状态：正在播放、已听完、普通。 */
internal enum class TrackState { Normal, Playing, Finished }

/** 正在播放优先于已听（正在播放的曲目不会同时显示成已听）。 */
internal fun trackStateOf(playing: Boolean, finished: Boolean): TrackState = when {
    playing -> TrackState.Playing
    finished -> TrackState.Finished
    else -> TrackState.Normal
}

/**
 * 曲目行：本地、ASMRONE、站点共用，以 ASMRONE 的样式为准。
 * 左侧图标随状态变（播放中、已听打勾、视频、音符），正在播放的整行带底色，已听标题变灰，
 * 右侧有字幕就显示字幕图标，其后是分区自己的操作（如本地的菜单）。
 *
 * @param leading 要换掉左侧状态图标时传（封面、时间戳等）
 * @param trailing 字幕图标之后的分区专属操作
 */
@Composable
internal fun TrackRow(
    title: String,
    subtitle: String?,
    state: TrackState,
    modifier: Modifier = Modifier,
    video: Boolean = false,
    hasSubtitle: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    titlePadding: PaddingValues = PaddingValues(horizontal = 12.dp),
    titleMaxLines: Int = 2,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    DirectoryTrackRow(
        title = title,
        subtitle = subtitle,
        titleStyle = MaterialTheme.typography.bodyLarge,
        // 已听标题变灰
        titleColor = if (state == TrackState.Finished) colors.onSurfaceVariant else colors.onSurface,
        modifier = modifier,
        containerColor = if (state == TrackState.Playing) colors.secondaryContainer else Color.Transparent,
        contentPadding = contentPadding,
        titlePadding = titlePadding,
        titleMaxLines = titleMaxLines,
        leading = leading ?: {
            // 已听标记占左侧图标位（打勾替代音符），不与字幕图标挤在一起
            Icon(
                when {
                    state == TrackState.Playing -> Icons.Rounded.GraphicEq
                    state == TrackState.Finished -> Icons.Rounded.CheckCircle
                    video -> Icons.Rounded.PlayArrow
                    else -> Icons.Rounded.MusicNote
                },
                if (state == TrackState.Finished) "已听" else null,
                tint = if (state == TrackState.Normal) colors.onSurfaceVariant else colors.primary,
            )
        },
        trailing = {
            if (hasSubtitle) {
                Icon(Icons.Rounded.Subtitles, "有字幕", Modifier.padding(start = 8.dp).size(20.dp), tint = colors.tertiary)
            }
            trailing()
        },
        onClick = onClick,
    )
}
