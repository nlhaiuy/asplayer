package com.nlhaiuy.asplayer.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.sp
import com.nlhaiuy.asplayer.BuildConfig
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.update.ShizukuState
import com.nlhaiuy.asplayer.update.UpdateManager
import com.nlhaiuy.asplayer.update.UpdateState

@Composable
fun UpdateSettings(updates: UpdateManager) {
    SettingRow("自动更新") { Switch(updates.auto, updates::updateAuto) }
    SettingRow("Shizuku 静默安装") {
        when (updates.shizuku) {
            ShizukuState.READY -> Hint2("已授权")
            ShizukuState.NEEDS_PERMISSION -> TextButton(updates::requestShizuku) { Text("授权") }
            ShizukuState.UNAVAILABLE -> Hint2("未运行")
        }
    }
    if (updates.shizuku == ShizukuState.READY) {
        SettingRow("悬浮窗、通知、安装、后台权限") {
            TextButton(updates::grantPermissions) { Text(updates.grantResult ?: "一键授权") }
        }
    }
    val state = updates.state
    SettingRow("版本 ${BuildConfig.VERSION_NAME}") {
        when (state) {
            UpdateState.Checking -> Hint2("检查中…")
            is UpdateState.Downloading -> Hint2("下载中 ${(state.progress * 100).toInt()}%")
            UpdateState.Installing -> Hint2("安装中…")
            is UpdateState.Ready -> TextButton(updates::installNow) { Text("安装 ${state.name}") }
            else -> TextButton({ updates.check(manual = true) }) {
                Text(if (state == UpdateState.UpToDate) "已是最新" else "检查更新")
            }
        }
    }
    if (state is UpdateState.Failed) Hint2(state.message)
}

@Composable
private fun Hint2(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
}

@Composable
fun UpdateDialog(model: PlayerViewModel) {
    val updates = model.updates
    val ready = updates.state as? UpdateState.Ready ?: return
    if (!updates.prompt) return
    AlertDialog(
        onDismissRequest = { updates.prompt = false },
        title = { Text("发现新版本 ${ready.name}") },
        text = { Text("安装时应用会关闭，正在播放的音频将停止。") },
        confirmButton = { TextButton(updates::installNow) { Text("安装") } },
        dismissButton = { TextButton({ updates.prompt = false }) { Text("稍后") } },
    )
}
