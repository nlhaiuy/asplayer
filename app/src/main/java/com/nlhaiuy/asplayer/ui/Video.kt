package com.nlhaiuy.asplayer.ui

import androidx.annotation.OptIn
import androidx.compose.ui.res.painterResource
import com.nlhaiuy.asplayer.R
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.res.stringResource

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** 视频画面：Media3 的 Compose 组件按视频尺寸自动留黑边；右下角可切到全屏。 */
@OptIn(UnstableApi::class)
@Composable
internal fun VideoFrame(
    player: Player?,
    fullState: MutableState<Boolean>,
    landscapeState: MutableState<Boolean>,
    modifier: Modifier = Modifier,
) {
    // 全屏状态由 NowPlaying 持有（横竖分支之上），旋转切分支组合销毁重建也不丢
    var full by fullState
    var landscape by landscapeState
    val activity = LocalContext.current.findActivity()
    DisposableEffect(full, landscape, activity) {
        activity?.requestedOrientation = when {
            !full -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        onDispose {
            // 切分支销毁重建时新实例会重新设方向；切音频/离开播放页则在此释放方向锁
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    Box(modifier.clip(RoundedCornerShape(20.dp)).background(Color.Black)) {
        // 同一个播放器同时只能把画面交给一个界面，全屏时这里先不显示
        if (!full) ContentFrame(player, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        IconButton({ full = true }, Modifier.align(Alignment.BottomEnd)) {
            Icon(painterResource(R.drawable.ic_fullscreen_rounded_fill1), stringResource(R.string.video_activity_1), tint = Color.White)
        }
    }
    if (full) {
        // 全屏弹窗共用壳：背景随主题、右上关闭、返回关闭，与插画/文档/验证一致
        FullscreenDialog(
            onClose = { full = false; landscape = false },
            closeIcon = R.drawable.ic_fullscreen_exit_rounded_fill1,
            closeDescription = stringResource(R.string.video_activity_2),
            darkCloseButton = true,
        ) {
            ContentFrame(player, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            // 双击任意处播放/暂停；暂停时中央显示播放键
            var playing by remember(player) { mutableStateOf(player?.isPlaying == true) }
            DisposableEffect(player) {
                val listener = object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                }
                player?.addListener(listener)
                onDispose { player?.removeListener(listener) }
            }
            Box(
                Modifier.fillMaxSize().pointerInput(player) {
                    detectTapGestures(onDoubleTap = {
                        if (player?.isPlaying == true) player.pause() else player?.play()
                    })
                },
            )
            if (!playing) {
                IconButton(
                    { player?.play() },
                    Modifier.align(Alignment.Center).size(72.dp)
                        .clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                ) {
                    Icon(painterResource(R.drawable.ic_play_arrow_rounded_fill1), stringResource(R.string.app_root_source_1), Modifier.size(40.dp), tint = Color.White)
                }
            }
            IconButton(
                { landscape = !landscape },
                Modifier.align(Alignment.BottomEnd).padding(12.dp)
                    .clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
            ) {
                Icon(
                    painterResource(R.drawable.ic_screen_rotation_rounded_fill0),
                    if (landscape) stringResource(R.string.video_on_is_playing_changed_1) else stringResource(R.string.video_on_is_playing_changed_2),
                    tint = Color.White,
                )
            }
        }
    }
}
