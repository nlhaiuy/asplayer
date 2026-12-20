package com.nlhaiuy.asplayer.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** 视频画面：Media3 的 Compose 组件按视频尺寸自动留黑边；右下角可切到全屏。 */
@OptIn(UnstableApi::class)
@Composable
internal fun VideoFrame(player: Player?, modifier: Modifier = Modifier) {
    // 旋转会重建 Activity，全屏/横屏状态要可保存，免得一转就退出全屏
    var full by rememberSaveable { mutableStateOf(false) }
    var landscape by rememberSaveable { mutableStateOf(false) }
    val activity = LocalContext.current.findActivity()
    DisposableEffect(full, landscape, activity) {
        activity?.requestedOrientation = when {
            !full -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        onDispose {
            if (!full) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    Box(modifier.clip(RoundedCornerShape(20.dp)).background(Color.Black)) {
        // 同一个播放器同时只能把画面交给一个界面，全屏时这里先不显示
        if (!full) ContentFrame(player, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        IconButton({ full = true }, Modifier.align(Alignment.BottomEnd)) {
            Icon(Icons.Rounded.Fullscreen, "全屏", tint = Color.White)
        }
    }
    if (full) {
        // 全屏弹窗共用壳：背景随主题、右上关闭、返回关闭，与插画/文档/验证一致
        FullscreenDialog(
            onClose = { full = false; landscape = false },
            closeIcon = Icons.Rounded.FullscreenExit,
            closeDescription = "退出全屏",
        ) {
            ContentFrame(player, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            IconButton(
                { landscape = !landscape },
                Modifier.align(Alignment.BottomEnd).padding(12.dp)
                    .clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
            ) {
                Icon(
                    Icons.Rounded.ScreenRotation,
                    if (landscape) "竖屏" else "横屏",
                    tint = Color.White,
                )
            }
        }
    }
}
