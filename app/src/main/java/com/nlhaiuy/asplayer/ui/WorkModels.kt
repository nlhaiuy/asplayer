package com.nlhaiuy.asplayer.ui

import com.nlhaiuy.asplayer.R
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource

/**
 * 作品卡片的统一模型：本地、ASMRONE、站点各自把自己的数据翻译成它，卡片只画这一份。
 * 封面角标：左上年龄分级、右上字幕图标、左下编号；没有的就不画。
 *
 * @param coverKey 共享元素转场的封面标识（卡片与详情页同一个）
 * @param ageTag 年龄分级文字（如“R18”），没有就是 null
 */
@Immutable
internal class WorkCardModel(
    val coverKey: String,
    val cover: String?,
    val title: String,
    val subtitle: String,
    val trailingSubtitle: String? = null,
    val ageTag: com.nlhaiuy.asplayer.core.UiText? = null,
    val hasSubtitle: Boolean = false,
    /** 本地字幕包有这部：右上显示「本地」徽标（优先于在线徽标与站内字幕图标）。 */
    val localSubtitle: Boolean = false,
    /** 在线字幕源有这部（本地包没有时）：右上显示「在线」徽标。 */
    val onlineSubtitle: Boolean = false,
    val code: String? = null,
    /** 来源标（EMOE 本地/ASMRONE/ASMR18/质量筛出），右下角。 */
    val sourceTag: com.nlhaiuy.asplayer.core.UiText? = null,
    val coverFallbacks: List<String> = emptyList(),
    val onLongClick: (() -> Unit)? = null,
    val onClick: () -> Unit,
)

/** 画一张统一模型的作品卡片。 */
@Composable
internal fun WorkCard(model: WorkCardModel, modifier: Modifier = Modifier) {
    WorkCard(
        cover = model.cover,
        coverFallbacks = model.coverFallbacks,
        onLongClick = model.onLongClick,
        coverKey = model.coverKey,
        title = model.title,
        subtitle = model.subtitle,
        trailingSubtitle = model.trailingSubtitle,
        modifier = modifier,
        onClick = model.onClick,
    ) {
        model.ageTag?.let { CoverTag(it.text(), Modifier.align(Alignment.TopStart).padding(8.dp)) }
        // 字幕图标在右上角，与左上角年龄分级分开；编号在左下，销量和评分不在封面上显示
        val badge = com.nlhaiuy.asplayer.core.OnlineSubRules.badge(
            model.localSubtitle, model.onlineSubtitle,
        )
        if (badge != null) {
            CoverTag(stringResource(badge), Modifier.align(Alignment.TopEnd).padding(8.dp), icon = R.drawable.ic_subtitles_rounded_fill1, description = stringResource(R.string.work_models_badge_1, stringResource(badge)))
        } else if (model.hasSubtitle) {
            CoverTag(null, Modifier.align(Alignment.TopEnd).padding(8.dp), icon = R.drawable.ic_subtitles_rounded_fill1, description = stringResource(R.string.track_row_colors_1))
        }
        model.code?.let { CoverTag(it, Modifier.align(Alignment.BottomStart).padding(8.dp)) }
        model.sourceTag?.let { CoverTag(it.text(), Modifier.align(Alignment.BottomEnd).padding(8.dp)) }
    }
}
