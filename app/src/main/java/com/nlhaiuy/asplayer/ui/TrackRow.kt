package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.res.painterResource
import com.nlhaiuy.asplayer.R
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource

/** 序号编号文本：两位补零（01、02…），超过 99 自然三位；目录编号列与播放队列共用。 */
internal fun trackNumberText(number: Int): String = "%02d".format(number)

/** 曲目此刻的状态：正在播放、已听完、普通。 */
internal enum class TrackState { Normal, Playing, Finished }

/** 正在播放优先于已听（正在播放的曲目不会同时显示成已听）。 */
internal fun trackStateOf(playing: Boolean, finished: Boolean): TrackState = when {
    playing -> TrackState.Playing
    finished -> TrackState.Finished
    else -> TrackState.Normal
}


/**
 * 标题开头的序号（01、1.、【01】、track01、TR01_、Tr_01、01_、#1.、No.1 等写法），没有返回 null。
 * 只认 1-3 位数字，后面必须跟分隔符或非数字字符，年份这类四位数字不算；
 * #/No./Tr 后面没有数字（如「#特典」「Tr_ex」）不算。
 */
private val leadingNumberRegex = Regex(
    """^\s*(?:#|＃|no\.?)?\s*[\[【(（]?\s*(?:(?:track|tr)[\s._\-]*(?=\d))?0*(\d{1,3})(?!\d)\s*[\]】)）]?\s*[._\-、:：]?\s*""",
    RegexOption.IGNORE_CASE,
)

internal fun leadingTrackNumber(title: String): Int? =
    leadingNumberRegex.find(title)?.groupValues?.get(1)?.toIntOrNull()

/** 剥掉标题开头的序号；剥完为空（标题只有序号）时保留原样。 */
internal fun stripLeadingTrackNumber(title: String): String {
    val match = leadingNumberRegex.find(title) ?: return title
    return title.substring(match.range.last + 1).trim().ifEmpty { title }
}

/**
 * 整组标题要不要剥序号：大多数标题的开头序号与组内顺序同差值（连续递增，
 * 如 01、02、03…或从 00 开始的 00、01、02…）才剥，防止把标题本身的数字
 * （年份等）误剥；ex01 这类个别对不上的不影响整组，序号断续（01、02、05…）不剥。
 */
internal fun groupTitlesStripNumbers(titles: List<String>): Boolean {
    if (titles.isEmpty()) return false
    val offsets = titles.withIndex().mapNotNull { (index, title) ->
        leadingTrackNumber(title)?.let { it - index }
    }
    if (offsets.isEmpty()) return false
    val matched = offsets.groupingBy { it }.eachCount().values.max()
    return matched * 2 > titles.size && (matched >= 2 || offsets.single() == 1)
}

/**
 * 曲目行：本地、ASMRONE、站点共用，以 ASMRONE 的样式为准。
 * 左侧图标随状态变（播放中、已听打勾、视频、音符），正在播放的整行带底色，已听标题变灰，
 * 右侧有字幕就显示字幕图标；曲目操作统一走长按菜单，不再放三点按钮。
 *
 * @param number 组内序号（01、02…）：传了就在行首显示固定宽度编号列，播放中/已听仍换状态图标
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
    number: Int? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    DirectoryTrackRow(
        title = title,
        subtitle = subtitle,
        titleStyle = MaterialTheme.typography.bodyLarge,
        // 已听标题变灰
        titleColor = when (state) {
            TrackState.Playing -> colors.onPrimaryContainer
            TrackState.Finished -> colors.onSurfaceVariant
            TrackState.Normal -> colors.onSurface
        },
        modifier = modifier,
        // 当前曲目选中底色与菜单/页签统一 primaryContainer（审计 49）
        containerColor = if (state == TrackState.Playing) colors.primaryContainer else Color.Transparent,
        contentPadding = contentPadding,
        titlePadding = titlePadding,
        titleMaxLines = titleMaxLines,
        leading = leading ?: {
            // 编号列与状态图标共用行首固定宽度：播放中均衡器、已听打勾、其余显示序号
            Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                if (number != null && state == TrackState.Normal) {
                    Text(
                        trackNumberText(number),
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        color = colors.onSurfaceVariant,
                    )
                } else {
                    Icon(
                        painterResource(when {
                            state == TrackState.Playing -> R.drawable.ic_graphic_eq_rounded_fill1
                            state == TrackState.Finished -> R.drawable.ic_check_circle_rounded_fill1
                            video -> R.drawable.ic_play_arrow_rounded_fill1
                            else -> R.drawable.ic_music_note_rounded_fill1
                        }),
                        if (state == TrackState.Finished) stringResource(R.string.library_details_1) else null,
                        tint = when (state) {
                            TrackState.Playing -> colors.onPrimaryContainer
                            TrackState.Finished -> colors.primary
                            TrackState.Normal -> colors.onSurfaceVariant
                        },
                    )
                }
            }
        },
        trailing = {
            if (hasSubtitle) {
                Icon(painterResource(R.drawable.ic_subtitles_rounded_fill1), stringResource(R.string.track_row_colors_1), Modifier.padding(start = 8.dp).size(20.dp), tint = colors.tertiary)
            }
            trailing()
        },
        onLongClick = onLongClick,
        onClick = onClick,
    )
}

/** 长按菜单的共用队列项：本地与 ASMRONE 曲目行同一套。 */
@Composable
internal fun AppMenuScope.TrackQueueMenuItems(
    playback: com.nlhaiuy.asplayer.PlaybackViewModel,
    track: com.nlhaiuy.asplayer.core.Track,
    onDone: () -> Unit,
) {
    AppMenuItem(stringResource(R.string.track_row_app_menu_scope_1), { playback.playNext(track); onDone() }, icon = R.drawable.ic_playlist_play_rounded_fill1_automirrored)
    AppMenuItem(stringResource(R.string.track_row_app_menu_scope_2), { playback.addToQueue(track); onDone() }, icon = R.drawable.ic_playlist_add_rounded_fill1_automirrored)
}
