package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.playback.PlaybackControls

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(top = 12.dp)) {
        Text(
            title,
            Modifier.padding(start = 8.dp, bottom = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) { content() }
        }
    }
}

@Composable
internal fun SettingRow(label: String, trailing: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.bodyLarge)
        trailing()
    }
}

/** 连接式按钮组单选。 */
@Composable
private fun <T> Choices(label: String, options: List<T>, selected: T, text: (T) -> String, onSelect: (T) -> Unit) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(label, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            options.forEachIndexed { index, option ->
                ToggleButton(
                    checked = option == selected,
                    onCheckedChange = { onSelect(option) },
                    modifier = Modifier.weight(1f),
                    shapes = when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                ) { Text(text(option), maxLines = 1) }
            }
        }
    }
}

@Composable
fun SettingsScreen(model: PlayerViewModel, onAddFolder: () -> Unit) {
    val floating by PlaybackControls.floating.collectAsStateWithLifecycle()
    val setFloating = rememberFloatingToggle(model)
    Page("设置") {
        item {
            Section("资料库") {
                model.roots.forEach { root ->
                    SettingRow(folderLabel(root)) {
                        IconButton({ model.removeRoot(root) }) { Icon(Icons.Rounded.Close, "移除文件夹") }
                    }
                }
                SettingRow("添加文件夹") { IconButton(onAddFolder) { Icon(Icons.Rounded.Add, "添加") } }
                SettingRow("自动更新资料库") { Switch(model.autoScan, model::updateAutoScan) }
                SettingRow("按 RJ 号联网获取封面") { Switch(model.onlineCovers, model::updateOnlineCovers) }
                SettingRow("重新扫描") {
                    IconButton(model::rescan, enabled = !model.scanning) { Icon(Icons.Rounded.Refresh, "扫描") }
                }
            }
        }
        item {
            Section("播放") {
                SettingRow("记忆播放进度") { Switch(model.resume, model::updateResume) }
                Choices("快进快退", listOf(5, 10, 15, 30), model.skipSeconds, { "$it 秒" }, model::updateSkipSeconds)
            }
        }
        item {
            Section("悬浮歌词") {
                SettingRow("在其他应用上显示歌词") { Switch(floating.enabled, setFloating) }
                SettingRow("锁定（触摸穿透）") {
                    Switch(
                        floating.locked,
                        { locked -> model.updateFloating { it.copy(locked = locked) } },
                        enabled = floating.enabled,
                    )
                }
                SettingRow("恢复默认位置") {
                    IconButton({ model.updateFloating { it.copy(y = -1) } }, enabled = floating.enabled) {
                        Icon(Icons.Rounded.Refresh, "恢复默认位置")
                    }
                }
            }
        }
        item {
            Section("歌词") {
                SettingRow("显示歌词时屏幕常亮") { Switch(model.keepScreenOn, model::updateKeepScreenOn) }
                Choices(
                    "字号",
                    listOf(18, 22, 28),
                    model.lyricSize,
                    { if (it == 18) "小" else if (it == 22) "中" else "大" },
                    model::updateLyricSize,
                )
            }
        }
        item { Section("软件更新") { UpdateSettings(model.updates) { model.state.playing } } }
    }
}
