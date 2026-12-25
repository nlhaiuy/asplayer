package com.nlhaiuy.asplayer.ui

import com.nlhaiuy.asplayer.R
import com.nlhaiuy.asplayer.core.CoverMetric
import com.nlhaiuy.asplayer.core.CoverMetricKind
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource

/**
 * 作品卡片的统一模型：本地、ASMRONE、站点各自把自己的数据翻译成它，卡片只画这一份。
 * 封面角标：左上年龄分级、右上字幕图标、左下编号、右下当前列表条件指标；没有的就不画。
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
    /** 本地字幕包有这部：右上显示字幕图标（优先于在线与站内；来源只进无障碍描述）。 */
    val localSubtitle: Boolean = false,
    /** 在线字幕源有这部（本地包没有时）：右上显示字幕图标。 */
    val onlineSubtitle: Boolean = false,
    val code: String? = null,
    /** 来源标（EMOE 本地/ASMRONE/ASMR18/质量筛出），右下角；有指标时让位给指标。 */
    val sourceTag: com.nlhaiuy.asplayer.core.UiText? = null,
    /** 当前列表条件指标（销量排序显销量、评分排序显评分…），右下角，优先于来源标。 */
    val metric: CoverMetric? = null,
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
        // 字幕图标在右上角，与左上角年龄分级分开；编号在左下，条件指标在右下
        val badge = com.nlhaiuy.asplayer.core.OnlineSubRules.badge(
            model.localSubtitle, model.onlineSubtitle,
        )
        if (badge != null) {
            CoverTag(null, Modifier.align(Alignment.TopEnd).padding(8.dp), icon = R.drawable.ic_subtitles_rounded_fill1, description = stringResource(R.string.work_models_badge_1, stringResource(badge)))
        } else if (model.hasSubtitle) {
            CoverTag(null, Modifier.align(Alignment.TopEnd).padding(8.dp), icon = R.drawable.ic_subtitles_rounded_fill1, description = stringResource(R.string.badge_site_subtitle))
        }
        val metric = model.metric
        // RJ/指标行去掉小色块，改底部渐变遮罩（见 CoverScrimBrush，36dp 矮淡版）；左上年龄、右上字幕小色块不在本次范围
        if (model.code != null || metric != null || model.sourceTag != null) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(36.dp).background(CoverScrimBrush))
        }
        model.code?.let { CoverTag(it, Modifier.align(Alignment.BottomStart).padding(8.dp), background = false) }
        // 右下：指标是逐作数值，优先；无指标可显时才画来源标（EMOE 来源筛选回声）
        if (metric != null) {
            CoverTag(
                metric.text,
                Modifier.align(Alignment.BottomEnd).padding(8.dp),
                icon = when (metric.kind) {
                    CoverMetricKind.Downloads -> R.drawable.ic_shopping_cart_rounded_fill1
                    CoverMetricKind.Rating -> R.drawable.ic_star_rounded_fill1
                    CoverMetricKind.Duration -> R.drawable.ic_schedule_rounded_fill0
                    CoverMetricKind.Date -> null
                },
                background = false,
                description = stringResource(
                    when (metric.kind) {
                        CoverMetricKind.Downloads -> R.string.cover_metric_downloads_desc
                        CoverMetricKind.Rating -> R.string.cover_metric_rating_desc
                        CoverMetricKind.Duration -> R.string.cover_metric_duration_desc
                        CoverMetricKind.Date -> R.string.cover_metric_date_desc
                    },
                    metric.text,
                ),
            )
        } else {
            model.sourceTag?.let { CoverTag(it.text(), Modifier.align(Alignment.BottomEnd).padding(8.dp), background = false) }
        }
    }
}
