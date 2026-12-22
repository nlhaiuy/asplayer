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

@Composable
fun UpdateSettings(updates: UpdateManager, isPlaying: () -> Boolean) {
    SwitchRow("自动更新", updates.auto) { updates.updateAuto(it) }
    // 授权完成后不再占位
    if (updates.shizuku != ShizukuState.READY) {
        SettingRow("Shizuku 静默安装") {
            when (updates.shizuku) {
                ShizukuState.NEEDS_PERMISSION -> RowButton("授权", updates::requestShizuku)
                else -> Note("未运行")
            }
        }
    }
    if (!updates.allGranted) {
        SettingRow("应用权限") {
            if (updates.shizuku == ShizukuState.READY) {
                RowButton(updates.grantResult?.takeIf { it != "已授权" } ?: "一键授权", updates::grantPermissions)
            } else {
                Note("未授权")
            }
        }
    }
    val state = updates.state
    SettingRow("版本 ${BuildConfig.VERSION_NAME}") {
        when (state) {
            UpdateState.Checking -> Note("检查中…")
            is UpdateState.Downloading -> Note("下载中 ${(state.progress * 100).toInt()}%")
            UpdateState.Installing -> Note("安装中…")
            is UpdateState.Ready -> RowButton("安装 ${state.name}") {
                // 正在播放时先确认
                if (isPlaying()) updates.prompt = true else updates.installNow()
            }
            else -> RowButton(if (state == UpdateState.UpToDate) "已是最新" else "检查更新") {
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
        title = { Text("发现新版本 ${ready.name}") },
        text = {
            Text(if (playbackState.playerState.playing) "安装时应用会关闭，正在播放的音频将停止。" else "安装时应用会关闭。")
        },
        confirmButton = { TextButton(updates::installNow, ButtonDefaults.shapes()) { Text("安装") } },
        dismissButton = { TextButton({ updates.prompt = false }, ButtonDefaults.shapes()) { Text("稍后") } },
    )
}

/** 下载、安装更新时在顶部给一个不挡内容的提示。 */
@Composable
fun UpdateBanner(playback: PlaybackViewModel, modifier: Modifier = Modifier) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val state = playback.updates.state
    val text = when (state) {
        is UpdateState.Downloading -> "正在下载更新 ${(state.progress * 100).toInt()}%"
        UpdateState.Installing -> "正在安装更新…"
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
