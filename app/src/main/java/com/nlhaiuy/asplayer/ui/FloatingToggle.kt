package com.nlhaiuy.asplayer.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.nlhaiuy.asplayer.PlaybackViewModel

/** 返回悬浮歌词开关；缺少悬浮窗权限时先跳转系统设置授权。 */
@Composable
fun rememberFloatingToggle(playback: PlaybackViewModel): (Boolean) -> Unit {
    val context = LocalContext.current

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    fun enable() {
        playback.updateFloating { it.copy(enabled = true, locked = false) }
        when {
            playback.uiState.value.plainLines.isNotEmpty() -> toast("纯文本歌词无法悬浮显示")
            playback.uiState.value.cues.isEmpty() -> toast("当前曲目没有歌词，有歌词时才显示")
            !playback.uiState.value.playerState.playing -> toast("悬浮歌词将在播放时显示")
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Settings.canDrawOverlays(context)) enable() else toast("未获得悬浮窗权限")
    }

    return { enabled ->
        when {
            !enabled -> playback.updateFloating { it.copy(enabled = false) }
            Settings.canDrawOverlays(context) -> enable()
            else -> {
                toast("请允许 ASPlayer 显示在其他应用上层")
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}"),
                )
                runCatching { permission.launch(intent) }.onFailure { toast("无法打开权限设置") }
            }
        }
    }
}
