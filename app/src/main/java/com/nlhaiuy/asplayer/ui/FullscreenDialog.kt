package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.nlhaiuy.asplayer.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * 全屏弹窗共用壳（插画查看、视频全屏、文档、站点验证都走这里）：
 * 背景随主题（surface）、顶部栏居中标题 + 右上关闭按钮、系统返回/手势关闭，
 * 各功能只提供内容。内容需要避开顶部栏时自己加 statusBarsPadding + 顶部内边距。
 */
@Composable
internal fun FullscreenDialog(
    onClose: () -> Unit,
    title: String? = null,
    titleStyle: TextStyle? = null,
    closeIcon: Int = R.drawable.ic_close_rounded_fill0,
    closeDescription: String? = null,
    darkCloseButton: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            content()
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .statusBarsPadding()
                    // 深色按钮模式（视频全屏）：右边缘距屏 12dp、距顶 12dp，与右下横屏按钮对齐
                    .padding(
                        horizontal = if (darkCloseButton) 12.dp else 4.dp,
                        vertical = if (darkCloseButton) 12.dp else 0.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 左侧占位与关闭按钮等宽，标题真正居中
                Spacer(Modifier.size(48.dp))
                Text(
                    title.orEmpty(),
                    Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = titleStyle ?: MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(
                    onClose,
                    if (darkCloseButton) Modifier.clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                    else Modifier,
                ) {
                    Icon(
                        painterResource(closeIcon),
                        closeDescription ?: stringResource(R.string.common_close),
                        tint = if (darkCloseButton) Color.White else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
