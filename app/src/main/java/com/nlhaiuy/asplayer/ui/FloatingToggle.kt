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
import com.nlhaiuy.asplayer.R
import androidx.compose.ui.res.stringResource

/** 返回悬浮歌词开关；缺少悬浮窗权限时先跳转系统设置授权。 */
@Composable
fun rememberFloatingToggle(playback: PlaybackViewModel): (Boolean) -> Unit {
    val context = LocalContext.current
    val noCuesLabel = stringResource(R.string.floating_toggle_enable_1)
    val notPlayingLabel = stringResource(R.string.floating_toggle_enable_2)
    val deniedLabel = stringResource(R.string.floating_toggle_permission_1)
    val needPermissionLabel = stringResource(R.string.floating_toggle_permission_2)
    val launchFailedLabel = stringResource(R.string.floating_toggle_intent_1)

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    fun enable() {
        playback.updateFloating { it.copy(enabled = true, locked = false) }
        if (playback.uiState.value.cues.isEmpty()) toast(noCuesLabel)
        else if (!playback.uiState.value.playerState.playing) toast(notPlayingLabel)
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Settings.canDrawOverlays(context)) enable() else toast(deniedLabel)
    }

    return { enabled ->
        when {
            !enabled -> playback.updateFloating { it.copy(enabled = false) }
            Settings.canDrawOverlays(context) -> enable()
            else -> {
                toast(needPermissionLabel)
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}"),
                )
                runCatching { permission.launch(intent) }.onFailure { toast(launchFailedLabel) }
            }
        }
    }
}
