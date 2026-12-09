package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame

/** 视频画面：Media3 的 Compose 组件按视频尺寸自动留黑边；右下角可切到全屏。 */
@OptIn(UnstableApi::class)
@Composable
internal fun VideoFrame(player: Player?, modifier: Modifier = Modifier) {
    var full by remember { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(20.dp)).background(Color.Black)) {
        // 同一个播放器同时只能把画面交给一个界面，全屏时这里先不显示
        if (!full) ContentFrame(player, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        IconButton({ full = true }, Modifier.align(Alignment.BottomEnd)) {
            Icon(Icons.Rounded.Fullscreen, "全屏", tint = Color.White)
        }
    }
    if (full) {
        Dialog({ full = false }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                ContentFrame(player, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                IconButton({ full = false }, Modifier.align(Alignment.TopEnd).statusBarsPadding()) {
                    Icon(Icons.Rounded.FullscreenExit, "退出全屏", tint = Color.White)
                }
            }
        }
    }
}
