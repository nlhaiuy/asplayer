package com.nlhaiuy.asplayer.ui

import com.nlhaiuy.asplayer.data.Storage
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.OnlineViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.data.FontScale
import com.nlhaiuy.asplayer.data.ThemeMode
import com.nlhaiuy.asplayer.playback.PlaybackBus

@Composable
fun SettingsScreen(library: LibraryViewModel, online: OnlineViewModel, playback: PlaybackViewModel, onBack: () -> Unit, onAddFolder: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val floating by PlaybackBus.floating.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val settings = libraryState.settings
    Page("设置", onBack) {
        item {
            Section("资料库") {
                val context = LocalContext.current
                val access = rememberStorageAccess(library, playback)
                if (!access.granted && libraryState.roots.any(Storage::isPath)) {
                    SettingRow("未获得文件访问权限", detail = "授权后才能扫描和播放已添加的文件夹") {
                        TextButton(access.request, ButtonDefaults.shapes()) { Text("授权") }
                    }
                }
                val volumes = remember { Storage.volumes(context) }
                libraryState.roots.forEach { root ->
                    val path = Storage.pathOf(root)
                    val shown = path?.let { Storage.display(it, volumes) }
                    SettingRow(path?.substringAfterLast('/') ?: Uri.decode(root).substringAfterLast(':'), detail = shown) {
                        IconButton({ library.removeRoot(root) }, IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Close, "移除文件夹") }
                    }
                }
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onAddFolder, ButtonDefaults.shapes()) { Text("添加文件夹") }
                    OutlinedButton(library::rescan, ButtonDefaults.shapes(), enabled = !libraryState.scanning) {
                        Text(if (libraryState.scanning) "扫描中…" else "重新扫描")
                    }
                }
            }
        }
        item {
            Section("在线") {
                FilterWordsRows(online)
            }
        }
        item {
            CacheSection(library)
        }
        item {
            Section("播放") {
                SwitchRow("外放时暂停", settings.pauseOnSpeaker, detail = "没连接耳机或蓝牙时不播放，并提示") { v ->
                    library.updateSettings { it.copy(pauseOnSpeaker = v) }
                }
                SwitchRow("高解析度 PCM 输出", settings.hiRes, detail = "24/32 bit 以浮点送出；杂音或无声时请关闭") { v ->
                    library.updateSettings { it.copy(hiRes = v) }
                }
            }
        }
        item {
            Section("外观与歌词") {
                Choices("主题", ThemeMode.entries.toList(), settings.theme, { it.label }) { v ->
                    library.updateSettings { it.copy(theme = v) }
                }
                Choices("字体大小", FontScale.entries.toList(), settings.fontScale, { it.label }) { v ->
                    library.updateSettings { it.copy(fontScale = v) }
                }
                // 歌词字号滑杆 16–36sp、1sp 步进、默认 26（Sona LyricsSettings 同规格）
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        Text("歌词字号", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Text("${settings.lyricSize} sp", color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = settings.lyricSize.toFloat(),
                        onValueChange = { v ->
                            library.updateSettings { it.copy(lyricSize = v.toInt().coerceIn(16, 36)) }
                        },
                        valueRange = 16f..36f,
                        steps = 19,
                    )
                }
                SwitchRow("歌词预览", settings.showsLyricsPreview, detail = "在标题下方显示当前歌词行") { v ->
                    library.updateSettings { it.copy(showsLyricsPreview = v) }
                }
                SwitchRow("点击歌词跳转", settings.lyricsClick) { v ->
                    library.updateSettings { it.copy(lyricsClick = v) }
                }
                SwitchRow("歌词模糊", settings.lyricsLineBlur, detail = "当前行以外渐次模糊") { v ->
                    library.updateSettings { it.copy(lyricsLineBlur = v) }
                }
                SwitchRow("歌词错峰滚动", settings.staggeredLyricsScroll, detail = "各行依次跟上，而不是整体移动") { v ->
                    library.updateSettings { it.copy(staggeredLyricsScroll = v) }
                }
                SwitchRow("歌词页显示播放控件", settings.showLyricsPlayerControls, detail = "进度条与播放按钮") { v ->
                    library.updateSettings { it.copy(showLyricsPlayerControls = v) }
                }
                SwitchRow("看歌词时屏幕常亮", settings.keepScreenOn) { v ->
                    library.updateSettings { it.copy(keepScreenOn = v) }
                }
                if (floating.enabled) {
                    SwitchRow("锁定悬浮歌词", floating.locked, detail = "触摸穿透") { locked ->
                        library.updateFloating { it.copy(locked = locked) }
                    }
                    SettingRow("悬浮歌词回到默认位置", onClick = { library.updateFloating { it.copy(y = -1) } })
                }
            }
        }
        item {
            CrashLogSection(settings.debugLog) { v ->
                library.updateSettings { it.copy(debugLog = v) }
            }
        }
        item { Section("软件更新") { UpdateSettings(playback.updates) { playbackState.playerState.playing } } }
    }
}

/** 全局筛选：黑名单（命中就不出现）和白名单（命中就保留，不受黑名单影响），作用于所有在线站点的发现、搜索列表，随账号同步。 */
@Composable
private fun FilterWordsRows(online: OnlineViewModel) {
    val state by online.uiState.collectAsStateWithLifecycle()
    var editing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Boolean?>(null) } // true 黑名单、false 白名单
    val block = state.settings.blockWords
    val allow = state.settings.allowWords
    fun count(text: String) = com.nlhaiuy.asplayer.core.SearchSyntax.tokens(text).size
    SettingRow(
        "黑名单",
        detail = if (count(block) == 0) "未设置；长按作品页里的标签、声优、社团也能屏蔽" else "${count(block)} 条",
        onClick = { editing = true },
    ) { Text("编辑", color = androidx.compose.material3.MaterialTheme.colorScheme.primary) }
    SettingRow(
        "白名单",
        detail = if (count(allow) == 0) "未设置；命中白名单的作品不受黑名单影响" else "${count(allow)} 条",
        onClick = { editing = false },
    ) { Text("编辑", color = androidx.compose.material3.MaterialTheme.colorScheme.primary) }
    val isBlock = editing ?: return
    var draft by androidx.compose.runtime.remember(isBlock) { androidx.compose.runtime.mutableStateOf(if (isBlock) block else allow) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { editing = null },
        title = { Text(if (isBlock) "黑名单" else "白名单") },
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
                    "多个条目用空格分隔，写法与搜索相同：\$tag:\$、\$va:\$、\$circle:\$ 分别按标签、声优、社团匹配，普通关键词匹配标题、编号、社团、声优和标签。" +
                        (if (isBlock) "命中黑名单的作品不出现在各在线站点的发现和搜索列表里（自己收藏、看过的不受影响）。"
                        else "命中白名单的作品一律保留，比如黑名单里有 \$tag:A\$，白名单里有 \$tag:B\$，同时带 A、B 的作品仍会显示。") +
                        "\n黑白名单会同步到登录的 ${com.nlhaiuy.asplayer.core.PartitionNames.ASMR} 账号。",
                    Modifier.padding(top = 8.dp),
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton({
                if (isBlock) online.updateFilterWords(draft, allow) else online.updateFilterWords(block, draft)
                editing = null
            }, ButtonDefaults.shapes()) { Text("保存") }
        },
        dismissButton = { androidx.compose.material3.TextButton({ editing = null }, ButtonDefaults.shapes()) { Text("取消") } },
    )
}

@Composable
private fun CacheSection(library: LibraryViewModel) {
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var sizes by remember { androidx.compose.runtime.mutableStateOf<Pair<Long, Long>?>(null) }
    var tick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(tick) {
        sizes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val image = coil3.SingletonImageLoader.get(context).diskCache?.size ?: 0L
            image to library.audioCacheSize(context)
        }
    }
    Section("缓存") {
        SwitchRow(
            "预加载下一首",
            libraryState.settings.preloadNext,
            detail = "当前这首快播完时，先把下一首的开头下载好；听过的在线音频也会缓存",
        ) { v -> library.updateSettings { it.copy(preloadNext = v) } }
        fun fmt(bytes: Long) = android.text.format.Formatter.formatShortFileSize(context, bytes)
        SettingRow(
            "图片与音频缓存",
            detail = sizes?.let { "图片 ${fmt(it.first)} · 音频 ${fmt(it.second)}" } ?: "计算中…",
        ) {
            TextButton({
                coil3.SingletonImageLoader.get(context).memoryCache?.clear()
                Thread {
                    coil3.SingletonImageLoader.get(context).diskCache?.clear()
                    library.clearAudioCache(context)
                    android.os.Handler(android.os.Looper.getMainLooper()).post { tick++ }
                }.start()
            }, ButtonDefaults.shapes()) { Text("清除") }
        }
    }
}
