package com.nlhaiuy.asplayer.ui

import com.nlhaiuy.asplayer.data.Storage
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
                        TextButton(access.request, shapes = ButtonDefaults.shapes()) { Text("授权") }
                    }
                }
                val volumes = remember { Storage.volumes(context) }
                model.roots.forEach { root ->
                    val path = Storage.pathOf(root)
                    val shown = path?.let { Storage.display(it, volumes) }
                    SettingRow(path?.substringAfterLast('/') ?: Uri.decode(root).substringAfterLast(':'), detail = shown) {
                        IconButton({ model.removeRoot(root) }, IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Close, "移除文件夹") }
                    }
                }
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onAddFolder, shapes = ButtonDefaults.shapes()) { Text("添加文件夹") }
                    OutlinedButton(model::rescan, enabled = !model.scanning, shapes = ButtonDefaults.shapes()) {
                        Text(if (model.scanning) "扫描中…" else "重新扫描")
                    }
                }
            }
        }
        item {
            Section("在线") {
                BlockWordsRow(model)
            }
        }
        item {
            CacheSection(model)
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

/** 屏蔽关键词：语法与搜索相同，命中的作品不出现在在线搜索结果里。 */
@Composable
private fun BlockWordsRow(model: PlayerViewModel) {
    val words = model.settings.blockWords
    var edit by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val count = com.nlhaiuy.asplayer.core.SearchSyntax.parse(words).count { !it.exclude }
    SettingRow(
        "屏蔽关键词",
        detail = if (count == 0) "未设置；长按作品页里的标签、声优、社团也能屏蔽" else "$count 条",
        onClick = { edit = true },
    ) { Text("编辑", color = androidx.compose.material3.MaterialTheme.colorScheme.primary) }
    if (edit) {
        var draft by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(words) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { edit = false },
            title = { Text("屏蔽关键词") },
            text = {
                androidx.compose.foundation.layout.Column {
                    androidx.compose.material3.OutlinedTextField(
                        draft,
                        { draft = it },
                        Modifier.fillMaxWidth(),
                        minLines = 3,
                        placeholder = { Text("\$tag:名称\$ \$va:名称\$ \$circle:名称\$ 关键词") },
                    )
                    Text(
                        "多个条目用空格分隔，写法与搜索相同：\$tag:\$、\$va:\$、\$circle:\$ 分别按标签、声优、社团屏蔽，普通关键词匹配标题、编号、社团、声优和标签。只作用于发现页的搜索结果。\n例外：写成 \$-tag:名称\$（或 -关键词）的条目表示“包含它就不屏蔽”，比如屏蔽 \$tag:A\$ 但保留同时带 \$tag:B\$ 的作品。",
                        Modifier.padding(top = 8.dp),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton({
                    model.updateSettings { it.copy(blockWords = draft.trim()) }
                    model.onlineReload()
                    edit = false
                }, shapes = ButtonDefaults.shapes()) { Text("保存") }
            },
            dismissButton = { androidx.compose.material3.TextButton({ edit = false }, shapes = ButtonDefaults.shapes()) { Text("取消") } },
        )
    }
}

@Composable
private fun CacheSection(model: PlayerViewModel) {
    val context = LocalContext.current
    var sizes by remember { androidx.compose.runtime.mutableStateOf<Pair<Long, Long>?>(null) }
    var tick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(tick) {
        sizes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val image = coil3.SingletonImageLoader.get(context).diskCache?.size ?: 0L
            image to com.nlhaiuy.asplayer.playback.AudioCache.size(context)
        }
    }
    Section("缓存") {
        SwitchRow(
            "预加载下一首",
            model.settings.preloadNext,
            detail = "当前这首快播完时，先把下一首的开头下载好；听过的在线音频也会缓存",
        ) { v -> model.updateSettings { it.copy(preloadNext = v) } }
        fun fmt(bytes: Long) = android.text.format.Formatter.formatShortFileSize(context, bytes)
        SettingRow(
            "图片与音频缓存",
            detail = sizes?.let { "图片 ${fmt(it.first)} · 音频 ${fmt(it.second)}" } ?: "计算中…",
        ) {
            TextButton({
                val loader = coil3.SingletonImageLoader.get(context)
                loader.memoryCache?.clear()
                loader.diskCache?.clear()
                Thread {
                    com.nlhaiuy.asplayer.playback.AudioCache.clear(context)
                    android.os.Handler(android.os.Looper.getMainLooper()).post { tick++ }
                }.start()
            }, shapes = ButtonDefaults.shapes()) { Text("清除") }
        }
    }
}
