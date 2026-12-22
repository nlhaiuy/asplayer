package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.res.painterResource
import com.nlhaiuy.asplayer.R
import com.nlhaiuy.asplayer.data.Storage
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.remember
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.platform.LocalContext
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
    val toggleFloating = rememberFloatingToggle(playback)
    Page("设置", onBack) {
        item(key = "settings-外观", contentType = "settings-section") {
            Section("外观") {
                Choices("主题", ThemeMode.entries.toList(), settings.theme, { it.label }) { v ->
                    library.updateSettings { it.copy(theme = v) }
                }
                Choices("字体大小", FontScale.entries.toList(), settings.fontScale, { it.label }) { v ->
                    library.updateSettings { it.copy(fontScale = v) }
                }
                SwitchRow("封面取色", settings.coverColor, detail = "全应用配色跟随当前播放封面") { v ->
                    library.updateSettings { it.copy(coverColor = v) }
                }
            }
        }
        item(key = "settings-播放", contentType = "settings-section") {
            Section("播放") {
                SwitchRow("外放时暂停", settings.pauseOnSpeaker, detail = "未连接耳机时暂停并提示") { v ->
                    library.updateSettings { it.copy(pauseOnSpeaker = v) }
                }
                SwitchRow("高解析度输出", settings.hiRes, detail = "杂音或无声时关闭") { v ->
                    library.updateSettings { it.copy(hiRes = v) }
                }
                SwitchRow(
                    "预加载下一首",
                    settings.preloadNext,
                    detail = "提前下载下一首的开头",
                ) { v -> library.updateSettings { it.copy(preloadNext = v) } }
            }
        }
        item(key = "settings-歌词", contentType = "settings-section") {
            Section("歌词") {
                PickRow(
                    "歌词字号",
                    listOf(18, 22, 28),
                    settings.lyricSize,
                    { if (it == 18) "小" else if (it == 22) "中" else "大" },
                ) { v -> library.updateSettings { it.copy(lyricSize = v) } }
                SwitchRow("屏幕常亮", settings.keepScreenOn) { v ->
                    library.updateSettings { it.copy(keepScreenOn = v) }
                }
            }
        }
        item(key = "settings-悬浮歌词", contentType = "settings-section") {
            Section("悬浮歌词") {
                SwitchRow("显示", floating.enabled, detail = "在其他应用上层显示歌词") { v ->
                    toggleFloating(v)
                }
                PickRow("字号", listOf(14, 16, 18, 20, 22, 24, 28), floating.textSize, { "$it" }) { v ->
                    library.updateFloating { it.copy(textSize = v) }
                }
                PickRow(
                    "颜色",
                    listOf(0, 1, 2, 3, 4),
                    floating.color,
                    { listOf("白", "紫", "粉", "绿", "黄")[it] },
                ) { v -> library.updateFloating { it.copy(color = v) } }
                PickRow("不透明度", listOf(100, 85, 70, 55), floating.alpha, { "$it%" }) { v ->
                    library.updateFloating { it.copy(alpha = v) }
                }
                SwitchRow("锁定位置", floating.locked, detail = "触摸穿透") { locked ->
                    library.updateFloating { it.copy(locked = locked) }
                }
                SettingRow("重置位置", onClick = { library.updateFloating { it.copy(y = -1) } })
            }
        }
        item(key = "settings-资料库", contentType = "settings-section") {
            Section("资料库") {
                val context = LocalContext.current
                val access = rememberStorageAccess(library, playback)
                if (!access.granted && libraryState.roots.any(Storage::isPath)) {
                    SettingRow("文件访问权限", detail = "未授权，无法扫描文件夹") {
                        TextButton(access.request, ButtonDefaults.shapes()) { Text("授权") }
                    }
                }
                val volumes = remember { Storage.volumes(context) }
                libraryState.roots.forEach { root ->
                    val path = Storage.pathOf(root)
                    val shown = path?.let { Storage.display(it, volumes) }
                    SettingRow(path?.substringAfterLast('/') ?: Uri.decode(root).substringAfterLast(':'), detail = shown) {
                        IconButton({ library.removeRoot(root) }, IconButtonDefaults.shapes()) { Icon(painterResource(R.drawable.ic_close_rounded_fill0), "移除文件夹") }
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
        item(key = "settings-在线", contentType = "settings-section") {
            Section("在线") {
                FilterWordsRows(online)
            }
        }
        item(key = "settings-cache", contentType = "settings-section") {
            CacheSection(library)
        }
        item(key = "settings-diagnostics", contentType = "settings-section") {
            CrashLogSection(
                settings.debugLog,
                { v -> library.updateSettings { it.copy(debugLog = v) } },
                settings.swipeHud,
                { v -> library.updateSettings { it.copy(swipeHud = v) } },
            )
        }
        item(key = "settings-update", contentType = "settings-section") { Section("更新") { UpdateSettings(playback.updates) { playbackState.playerState.playing } } }
    }
}

/** ASMRONE 黑白名单：只支持标签、声优、社团，只在 ASMRONE 生效，随账号同步。 */
@Composable
private fun FilterWordsRows(online: OnlineViewModel) {
    // 打开设置先预加载目录，保存黑白名单时不用等、也不会因目录没加载误删词条
    androidx.compose.runtime.LaunchedEffect(Unit) { online.loadCatalog() }
    val state by online.uiState.collectAsStateWithLifecycle()
    var editing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Boolean?>(null) } // true 黑名单、false 白名单
    val block = state.settings.blockWords
    val allow = state.settings.allowWords
    fun count(text: String) =
        com.nlhaiuy.asplayer.core.SearchSyntax.parse(text).count { it.kind in setOf("tag", "va", "circle") }
    SettingRow(
        "ASMRONE 黑名单",
        detail = if (count(block) == 0) "未设置" else "${count(block)} 条",
        onClick = { editing = true },
    ) { Text("编辑", color = androidx.compose.material3.MaterialTheme.colorScheme.primary) }
    SettingRow(
        "ASMRONE 白名单",
        detail = if (count(allow) == 0) "未设置" else "${count(allow)} 条",
        onClick = { editing = false },
    ) { Text("编辑", color = androidx.compose.material3.MaterialTheme.colorScheme.primary) }
    SyncStatusRow(online)
    val isBlock = editing ?: return
    // remember(isBlock) 而非 rememberTextFieldState（saveable）：弹窗重开/黑白名单切换应回到已保存词表，
    // 不恢复上次未保存的草稿，改变原行为
    val draft = remember(isBlock) {
        TextFieldState(com.nlhaiuy.asplayer.core.SearchSyntax.displayRuleTerms(if (isBlock) block else allow))
    }
    // 打开弹窗时的文本作基线：期间云端改过同一名单，保存只套草稿增删不整段覆盖
    val baseBlock = remember(isBlock) { com.nlhaiuy.asplayer.core.SearchSyntax.displayRuleTerms(block) }
    val baseAllow = remember(isBlock) { com.nlhaiuy.asplayer.core.SearchSyntax.displayRuleTerms(allow) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { editing = null },
        title = { Text(if (isBlock) "ASMRONE 黑名单" else "ASMRONE 白名单") },
        text = {
            // 键盘弹起时对话框可用高度变小：整块可滚动，说明文字不会被挤没
            androidx.compose.foundation.layout.Column(
                Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
            ) {
                androidx.compose.material3.OutlinedTextField(
                    state = draft,
                    modifier = Modifier.fillMaxWidth(),
                    // 旧 minLines=3、无 maxLines：最少 3 行高、多行不限高
                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3),
                    placeholder = { Text("\$tag:名称\$ \$va:名称\$ \$circle:名称\$") },
                )
                Text(
                    "只支持标签、声优、社团，只在 ASMRONE 生效，随账号同步。" +
                        if (isBlock) "命中的作品不出现在发现和搜索里。"
                        else "命中的作品不受黑名单影响。",
                    Modifier.padding(top = 8.dp),
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton({
                val text = draft.text.toString()
                if (isBlock) online.updateFilterWords(text, allow, baseBlock, baseAllow)
                else online.updateFilterWords(block, text, baseBlock, baseAllow)
                editing = null
            }, ButtonDefaults.shapes()) { Text("保存") }
        },
        dismissButton = { androidx.compose.material3.TextButton({ editing = null }, ButtonDefaults.shapes()) { Text("取消") } },
    )
}

/** 账号同步状态：上次成功/失败原因，手动同步；云端分片损坏时提供确认修复入口。 */
@Composable
private fun SyncStatusRow(online: OnlineViewModel) {
    val status by online.syncStatus.collectAsStateWithLifecycle()
    var confirmRepair by remember { androidx.compose.runtime.mutableStateOf(false) }
    val detail = when {
        status.syncing -> "同步中…"
        status.lastError != null -> status.lastError
        status.lastSuccessAt > 0 -> "上次同步 " + java.text.SimpleDateFormat(
            "MM-dd HH:mm", java.util.Locale.CHINA
        ).format(java.util.Date(status.lastSuccessAt))
        else -> "未同步"
    }
    SettingRow("账号同步", detail = detail) {
        if (status.needsRepair) {
            TextButton({ confirmRepair = true }, ButtonDefaults.shapes()) { Text("修复") }
        } else {
            TextButton({ online.manualSync() }, ButtonDefaults.shapes(), enabled = !status.syncing) {
                Text("同步")
            }
        }
    }
    if (confirmRepair) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmRepair = false },
            title = { Text("修复云端同步数据") },
            text = { Text("云端分片已损坏无法读取。修复会用本机当前的收藏和黑白名单整组覆盖云端，其他设备上未同步到本机的改动会丢失。") },
            confirmButton = {
                androidx.compose.material3.TextButton({
                    online.repairSync(); confirmRepair = false
                }, ButtonDefaults.shapes()) { Text("覆盖修复") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton({ confirmRepair = false }, ButtonDefaults.shapes()) {
                    Text("取消")
                }
            },
        )
    }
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
        fun fmt(bytes: Long) = android.text.format.Formatter.formatShortFileSize(context, bytes)
        SettingRow(
            "缓存大小",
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
