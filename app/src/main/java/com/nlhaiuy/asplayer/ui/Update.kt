package com.nlhaiuy.asplayer.ui

import androidx.compose.runtime.getValue

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.nlhaiuy.asplayer.BuildConfig
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.update.ShizukuState
import com.nlhaiuy.asplayer.update.UpdateManager
import com.nlhaiuy.asplayer.update.UpdateState
import com.nlhaiuy.asplayer.R
import androidx.compose.ui.res.stringResource

@Composable
fun UpdateSettings(updates: UpdateManager, isPlaying: () -> Boolean) {
    SwitchRow(stringResource(R.string.update_update_settings_1), updates.auto) { updates.updateAuto(it) }
    // 授权完成后不再占位
    if (updates.shizuku != ShizukuState.READY) {
        SettingRow(stringResource(R.string.update_update_settings_2)) {
            when (updates.shizuku) {
                ShizukuState.NEEDS_PERMISSION -> RowButton(stringResource(R.string.settings_access_3), updates::requestShizuku)
                else -> Note(stringResource(R.string.update_update_settings_3))
            }
        }
    }
    if (!updates.allGranted) {
        SettingRow(stringResource(R.string.update_update_settings_4)) {
            if (updates.shizuku == ShizukuState.READY) {
                RowButton(updates.grantResult?.takeIf { it != stringResource(R.string.folder_picker_button_4) } ?: stringResource(R.string.update_update_settings_5), updates::grantPermissions)
            } else {
                Note(stringResource(R.string.update_update_settings_6))
            }
        }
    }
    val state = updates.state
    SettingRow(stringResource(R.string.update_state_1, BuildConfig.VERSION_NAME)) {
        when (state) {
            UpdateState.Checking -> Note(stringResource(R.string.update_state_2))
            is UpdateState.Downloading -> Note(stringResource(R.string.update_state_3, (state.progress * 100).toInt()))
            UpdateState.Installing -> Note(stringResource(R.string.update_state_4))
            is UpdateState.Ready -> RowButton(stringResource(R.string.update_state_5, state.name)) {
                // 正在播放时先确认
                if (isPlaying()) updates.prompt = true else updates.installNow()
            }
            else -> RowButton(if (state == UpdateState.UpToDate) stringResource(R.string.update_state_6) else stringResource(R.string.update_state_7)) {
                updates.check(manual = true)
            }
        }
    }
    if (state is UpdateState.Failed) SettingRow(state.message)
}

/** 行尾的文字按钮：抵消按钮内边距，让文字与“已授权”和开关右缘对齐。 */
@Composable
private fun RowButton(text: String, onClick: () -> Unit) {
    TextButton(onClick, ButtonDefaults.shapes(), Modifier.offset(x = 12.dp)) { Text(text) }
}

@Composable
private fun Note(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
}

@Composable
fun UpdateDialog(playback: PlaybackViewModel) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val updates = playback.updates
    val ready = updates.state as? UpdateState.Ready ?: return
    if (!updates.prompt) return
    AlertDialog(
        onDismissRequest = { updates.prompt = false },
        title = { Text(stringResource(R.string.update_ready_1, ready.name)) },
        text = {
            Text(if (playbackState.playerState.playing) stringResource(R.string.update_ready_2) else stringResource(R.string.update_ready_3))
        },
        confirmButton = { TextButton(updates::installNow, ButtonDefaults.shapes()) { Text(stringResource(R.string.update_ready_4)) } },
        dismissButton = { TextButton({ updates.prompt = false }, ButtonDefaults.shapes()) { Text(stringResource(R.string.update_ready_5)) } },
    )
}

/** 下载、安装更新时在顶部给一个不挡内容的提示。 */
@Composable
fun UpdateBanner(playback: PlaybackViewModel, modifier: Modifier = Modifier) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val state = playback.updates.state
    val text = when (state) {
        is UpdateState.Downloading -> stringResource(R.string.update_text_1, (state.progress * 100).toInt())
        UpdateState.Installing -> stringResource(R.string.update_text_2)
        else -> return
    }
    androidx.compose.material3.Surface(
        modifier.androidx_statusBarsPadding().padding(top = 8.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shadowElevation = 4.dp,
    ) {
        androidx.compose.foundation.layout.Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            if (state is UpdateState.Downloading) {
                // 横幅是 inverseSurface 底：容器 inversePrimary、中心 inverseSurface，
                // 与 AppLoadingIndicator 的 primaryContainer 配色区分，不走共用件。
                androidx.compose.material3.ContainedLoadingIndicator(
                    progress = { state.progress },
                    modifier = Modifier.size(16.dp),
                    containerColor = MaterialTheme.colorScheme.inversePrimary,
                    indicatorColor = MaterialTheme.colorScheme.inverseSurface,
                )
            } else {
                androidx.compose.material3.ContainedLoadingIndicator(
                    modifier = Modifier.size(16.dp),
                    containerColor = MaterialTheme.colorScheme.inversePrimary,
                    indicatorColor = MaterialTheme.colorScheme.inverseSurface,
                )
            }
            Text(text, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}

private fun Modifier.androidx_statusBarsPadding(): Modifier = this.then(Modifier.statusBarsPadding())
