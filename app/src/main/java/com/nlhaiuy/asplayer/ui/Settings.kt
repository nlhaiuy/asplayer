package com.nlhaiuy.asplayer.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.data.ThemeMode
import com.nlhaiuy.asplayer.playback.PlaybackBus

@Composable
private fun Footnote(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun SettingsScreen(model: PlayerViewModel, onAddFolder: () -> Unit) {
    val floating by PlaybackBus.floating.collectAsStateWithLifecycle()
    val setFloating = rememberFloatingToggle(model)
    val settings = model.settings
    Page("设置") {
        item {
            Section("资料库") {
                model.roots.forEach { root ->
                    SettingRow(folderLabel(root)) {
                        IconButton({ model.removeRoot(root) }) { Icon(Icons.Rounded.Close, "移除文件夹") }
                    }
                }
                SettingRow("添加文件夹") { IconButton(onAddFolder) { Icon(Icons.Rounded.Add, "添加") } }
                SwitchRow("自动更新资料库", settings.autoScan) { v -> model.updateSettings { it.copy(autoScan = v) } }
                SettingRow("重新扫描") {
                    IconButton(model::rescan, enabled = !model.scanning) { Icon(Icons.Rounded.Refresh, "扫描") }
                }
            }
        }
        item {
            Section("作品资料") {
                SwitchRow("按 RJ 号联网获取封面和资料", settings.onlineInfo) { v ->
                    model.updateSettings { it.copy(onlineInfo = v) }
                }
                Choices(
                    "资料语言",
                    listOf("zh_CN", "ja_JP", "zh_TW", "en_US"),
                    settings.infoLocale,
                    { mapOf("zh_CN" to "简体", "ja_JP" to "日本語", "zh_TW" to "繁體", "en_US" to "EN")[it] ?: it },
                ) { v -> model.updateSettings { it.copy(infoLocale = v) } }
                Footnote("数据来自 DLsite。所在网络无法直连时需要代理。")
            }
        }
        item {
            Section("音频输出") {
                SwitchRow("高解析度 PCM 输出", settings.hiRes) { v -> model.updateSettings { it.copy(hiRes = v) } }
                Footnote("24 / 32 bit 音源以 32 bit 浮点送往系统。遇到杂音或无声时请关闭。实际链路见播放页的音频信息。")
            }
        }
        item {
            Section("播放") {
                SwitchRow("记忆播放进度", settings.resume) { v -> model.updateSettings { it.copy(resume = v) } }
                Choices(
                    "暂停较久后继续时回退",
                    listOf(0, 3, 5, 10),
                    settings.rewindSeconds,
                    { if (it == 0) "关" else "$it 秒" },
                ) { v -> model.updateSettings { it.copy(rewindSeconds = v) } }
                Choices("快进快退", listOf(5, 10, 15, 30), settings.skipSeconds, { "$it 秒" }) { v ->
                    model.updateSettings { it.copy(skipSeconds = v) }
                }
            }
        }
        item {
            Section("外观与歌词") {
                Choices("主题", ThemeMode.entries.toList(), settings.theme, { it.label }) { v ->
                    model.updateSettings { it.copy(theme = v) }
                }
                SwitchRow("显示歌词时屏幕常亮", settings.keepScreenOn) { v ->
                    model.updateSettings { it.copy(keepScreenOn = v) }
                }
                Choices(
                    "歌词字号",
                    listOf(18, 22, 28),
                    settings.lyricSize,
                    { if (it == 18) "小" else if (it == 22) "中" else "大" },
                ) { v -> model.updateSettings { it.copy(lyricSize = v) } }
            }
        }
        item {
            Section("悬浮歌词") {
                SettingRow("在其他应用上显示歌词") { androidx.compose.material3.Switch(floating.enabled, setFloating) }
                SwitchRow("锁定（触摸穿透）", floating.locked, enabled = floating.enabled) { locked ->
                    model.updateFloating { it.copy(locked = locked) }
                }
                SettingRow("恢复默认位置") {
                    IconButton({ model.updateFloating { it.copy(y = -1) } }, enabled = floating.enabled) {
                        Icon(Icons.Rounded.Refresh, "恢复默认位置")
                    }
                }
            }
        }
        item { Section("软件更新") { UpdateSettings(model.updates) { model.state.playing } } }
    }
}
