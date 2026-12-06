package com.nlhaiuy.asplayer.ui

import com.nlhaiuy.asplayer.data.Storage
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.data.ThemeMode
import com.nlhaiuy.asplayer.playback.PlaybackBus

@Composable
fun SettingsScreen(model: PlayerViewModel, onBack: () -> Unit, onAddFolder: () -> Unit) {
    val floating by PlaybackBus.floating.collectAsStateWithLifecycle()
    val settings = model.settings
    Page("设置", onBack) {
        item {
            Section("资料库") {
                val context = LocalContext.current
                val access = rememberStorageAccess(model)
                if (!access.granted && model.roots.any(Storage::isPath)) {
                    SettingRow("未获得文件访问权限", detail = "授权后才能扫描和播放已添加的文件夹") {
                        TextButton(access.request) { Text("授权") }
                    }
                }
                val volumes = remember { Storage.volumes(context) }
                model.roots.forEach { root ->
                    val path = Storage.pathOf(root)
                    val shown = path?.let { Storage.display(it, volumes) }
                    SettingRow(path?.substringAfterLast('/') ?: Uri.decode(root).substringAfterLast(':'), detail = shown) {
                        IconButton({ model.removeRoot(root) }) { Icon(Icons.Rounded.Close, "移除文件夹") }
                    }
                }
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onAddFolder) { Text("添加文件夹") }
                    OutlinedButton(model::rescan, enabled = !model.scanning) {
                        Text(if (model.scanning) "扫描中…" else "重新扫描")
                    }
                }
            }
        }
        item {
            Section("播放") {
                SwitchRow("外放时暂停", settings.pauseOnSpeaker, detail = "没连接耳机或蓝牙时不播放，并提示") { v ->
                    model.updateSettings { it.copy(pauseOnSpeaker = v) }
                }
                SwitchRow("高解析度 PCM 输出", settings.hiRes, detail = "24/32 bit 以浮点送出；杂音或无声时请关闭") { v ->
                    model.updateSettings { it.copy(hiRes = v) }
                }
            }
        }
        item {
            Section("外观与歌词") {
                Choices("主题", ThemeMode.entries.toList(), settings.theme, { it.label }) { v ->
                    model.updateSettings { it.copy(theme = v) }
                }
                PickRow(
                    "歌词字号",
                    listOf(18, 22, 28),
                    settings.lyricSize,
                    { if (it == 18) "小" else if (it == 22) "中" else "大" },
                ) { v -> model.updateSettings { it.copy(lyricSize = v) } }
                SwitchRow("看歌词时屏幕常亮", settings.keepScreenOn) { v ->
                    model.updateSettings { it.copy(keepScreenOn = v) }
                }
                if (floating.enabled) {
                    SwitchRow("锁定悬浮歌词", floating.locked, detail = "触摸穿透") { locked ->
                        model.updateFloating { it.copy(locked = locked) }
                    }
                    SettingRow("悬浮歌词回到默认位置", onClick = { model.updateFloating { it.copy(y = -1) } })
                }
            }
        }
        item { Section("软件更新") { UpdateSettings(model.updates) { model.state.playing } } }
    }
}
