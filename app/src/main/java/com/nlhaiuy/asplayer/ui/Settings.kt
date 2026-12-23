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
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import com.nlhaiuy.asplayer.core.OnlineKinds
import com.nlhaiuy.asplayer.core.RuleTerm
import com.nlhaiuy.asplayer.core.RuleTerms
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
    val state by online.uiState.collectAsStateWithLifecycle()
    var editing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Boolean?>(null) } // true 黑名单、false 白名单
    val blockTerms = RuleTerms.parseStored(state.settings.blockWords)
    val allowTerms = RuleTerms.parseStored(state.settings.allowWords)
    SettingRow(
        "ASMRONE 黑名单",
        detail = if (blockTerms.isEmpty()) "未设置" else "${blockTerms.size} 条",
        onClick = { editing = true },
    ) { Text("编辑", color = androidx.compose.material3.MaterialTheme.colorScheme.primary) }
    SettingRow(
        "ASMRONE 白名单",
        detail = if (allowTerms.isEmpty()) "未设置" else "${allowTerms.size} 条",
        onClick = { editing = false },
    ) { Text("编辑", color = androidx.compose.material3.MaterialTheme.colorScheme.primary) }
    SyncStatusRow(online)
    val isBlock = editing ?: return
    RuleTermsEditor(
        online = online,
        isBlock = isBlock,
        initial = if (isBlock) blockTerms else allowTerms,
        onDismiss = { editing = null },
    )
}

/**
 * 黑/白名单编辑器：已选条目是可删芯片，输入框打字出目录联想（与搜索同一行），
 * 点选或手打完整名称回车加入。草稿是条目集合，id 跟条目走，保存不再按名称解析。
 */
@Composable
private fun RuleTermsEditor(
    online: OnlineViewModel,
    isBlock: Boolean,
    initial: List<RuleTerm>,
    onDismiss: () -> Unit,
) {
    val state by online.uiState.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(state.account) { online.loadCatalog() }
    // 打开弹窗时的条目作基线：期间云端改过同一名单，保存只套草稿增删不整段覆盖；
    // remember(isBlock) 使弹窗重开/黑白切换回到已保存名单，不恢复未保存草稿
    val base = remember(isBlock) { initial }
    var selected by remember(isBlock) { androidx.compose.runtime.mutableStateOf(initial) }
    val input = remember(isBlock) { TextFieldState("") }
    var message by remember(isBlock) { androidx.compose.runtime.mutableStateOf<String?>(null) }
    val catalog = state.onlineCatalog

    fun displayName(term: RuleTerm): String =
        if (term.name.isNotBlank() && !term.name.startsWith("#")) term.name
        else catalog?.firstOrNull { it.kind == term.kind && it.id == term.id }?.name ?: term.name.ifBlank { "#${term.id}" }

    fun clearInput() = input.edit { replace(0, length, "") }

    fun add(term: RuleTerm) {
        if (selected.any { it.key == term.key }) {
            message = "已在名单里"
        } else {
            selected = RuleTerms.add(selected, term)
            message = null
        }
        clearInput()
    }

    fun addTyped() {
        val typed = input.text.toString().trim()
        if (typed.isEmpty()) return
        if (catalog == null) {
            message = if (state.account == null) "登录后才能添加" else "目录加载中…"
            return
        }
        val matches = RuleTerms.resolveTyped(catalog, typed)
        when (matches.size) {
            0 -> message = "未找到「$typed」"
            1 -> add(matches[0])
            else -> message = "有多个同名，请点下方联想选择"
        }
    }

    val query = input.text.toString().trim()
    val suggestions = if (query.isEmpty() || catalog == null) emptyList() else {
        val chosen = selected.map { it.key }.toSet()
        OnlineKinds.suggest(
            catalog.filter { it.id.isNotBlank() && "${it.kind}#${it.id}" !in chosen },
            query,
            4,
        ).map { Triple(it.kind, it.name, it.id) }
    }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isBlock) "ASMRONE 黑名单" else "ASMRONE 白名单") },
        text = {
            // 键盘弹起时对话框可用高度变小：整块可滚动，芯片与说明不会被挤没
            androidx.compose.foundation.layout.Column(
                Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
            ) {
                if (selected.isEmpty()) {
                    Text(
                        "未设置",
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        selected.forEach { term ->
                            Pill(
                                "${OnlineKinds.label(term.kind)} · ${displayName(term)}",
                                kindContainer(term.kind),
                                onClose = {
                                    selected = RuleTerms.remove(selected, term)
                                    message = null
                                },
                            ) {}
                        }
                    }
                }
                androidx.compose.material3.OutlinedTextField(
                    state = input,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    placeholder = { Text("输入标签、声优或社团名称") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    // 不调 performDefaultAction：回车只加入条目，不收键盘，可接着加下一条
                    onKeyboardAction = { addTyped() },
                )
                when {
                    suggestions.isNotEmpty() -> SuggestChipsRow(
                        suggestions,
                        contentPadding = PaddingValues(top = 8.dp, bottom = 4.dp),
                    ) { kind, name, id -> add(RuleTerm(kind, name, id)) }
                    query.isNotEmpty() && state.account == null -> Text(
                        "登录后输入时会联想标签、声优、社团",
                        Modifier.padding(top = 8.dp),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    query.isNotEmpty() && catalog == null -> Text(
                        "正在加载联想…",
                        Modifier.padding(top = 8.dp),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                message?.let {
                    Text(
                        it,
                        Modifier.padding(top = 4.dp),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                    )
                }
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
                online.saveFilterWords(isBlock, selected, base)
                onDismiss()
            }, ButtonDefaults.shapes()) { Text("保存") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onDismiss, ButtonDefaults.shapes()) { Text("取消") } },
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
