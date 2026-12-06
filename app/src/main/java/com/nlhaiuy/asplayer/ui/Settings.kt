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
    val setFloating = rememberFloatingToggle(model)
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
                SwitchRow("自动更新资料库", settings.autoScan) { v -> model.updateSettings { it.copy(autoScan = v) } }
                SwitchRow("联网获取作品资料", settings.onlineInfo, detail = "按 RJ 号从 DLsite 获取封面和信息，可能需要代理") { v ->
                    model.updateSettings { it.copy(onlineInfo = v) }
                }
                if (settings.onlineInfo) {
                    PickRow(
                        "资料语言",
                        listOf("zh_CN", "ja_JP", "zh_TW", "en_US"),
                        settings.infoLocale,
                        { mapOf("zh_CN" to "简体中文", "ja_JP" to "日本語", "zh_TW" to "繁體中文", "en_US" to "English")[it] ?: it },
                    ) { v -> model.updateSettings { it.copy(infoLocale = v) } }
                }
            }
        }
        item {
            Section("播放") {
                SwitchRow("高解析度 PCM 输出", settings.hiRes, detail = "24/32 bit 以浮点送出；杂音或无声时请关闭") { v ->
                    model.updateSettings { it.copy(hiRes = v) }
                }
                SwitchRow("记忆播放进度", settings.resume) { v -> model.updateSettings { it.copy(resume = v) } }
                PickRow(
                    "久停后继续时回退",
                    listOf(0, 3, 5, 10),
                    settings.rewindSeconds,
                    { if (it == 0) "关" else "$it 秒" },
                ) { v -> model.updateSettings { it.copy(rewindSeconds = v) } }
                PickRow("快进快退步长", listOf(5, 10, 15, 30), settings.skipSeconds, { "$it 秒" }) { v ->
                    model.updateSettings { it.copy(skipSeconds = v) }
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
                SwitchRow("悬浮歌词", floating.enabled, detail = "在其他应用上显示") { setFloating(it) }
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
