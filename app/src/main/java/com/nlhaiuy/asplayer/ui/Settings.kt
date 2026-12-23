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
import kotlinx.coroutines.launch

/** 设置二级页：低频组下沉，入口行带摘要；二级页是导航目的地，返回回设置一级页。 */
enum class SettingsSection(val id: String, val title: String) {
    Playback("playback", "播放"),
    Lyrics("lyrics", "歌词与悬浮歌词"),
    Library("library", "资料库"),
    Subpacks("subpacks", "字幕包"),
    Diagnostics("diagnostics", "诊断");

    companion object {
        fun fromId(id: String): SettingsSection? = entries.firstOrNull { it.id == id }
    }
}

/** 二级页入口行：标题、摘要、右箭头，整行可点。 */
@Composable
private fun SectionEntryRow(title: String, detail: String, onClick: () -> Unit) {
    SettingRow(title, detail = detail, onClick = onClick) { Chevron() }
}

@Composable
private fun Chevron() {
    Icon(
        painterResource(R.drawable.ic_chevron_right_rounded_fill1),
        contentDescription = null,
        tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 缓存占用（图片、音频字节数）；清除后 [tick] 变化重算。 */
@Composable
private fun rememberCacheSizes(library: LibraryViewModel, tick: Int): Pair<Long, Long>? {
    val context = LocalContext.current
    var sizes by remember { androidx.compose.runtime.mutableStateOf<Pair<Long, Long>?>(null) }
    androidx.compose.runtime.LaunchedEffect(tick) {
        sizes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val image = coil3.SingletonImageLoader.get(context).diskCache?.size ?: 0L
            image to library.audioCacheSize(context)
        }
    }
    return sizes
}

@Composable
fun SettingsScreen(
    library: LibraryViewModel,
    online: OnlineViewModel,
    playback: PlaybackViewModel,
    onBack: () -> Unit,
    onOpenSection: (SettingsSection) -> Unit,
    onAddFolder: () -> Unit,
) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val floating by PlaybackBus.floating.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val settings = libraryState.settings
    val context = LocalContext.current
    val cacheSizes = rememberCacheSizes(library, 0)
    // 一级页滚动位置由本页持有：进二级页返回后不跳回顶部
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    Page("设置", onBack, listState = listState) {
        item(key = "settings-外观", contentType = "settings-section") {
            Section("外观") {
                Choices("主题", ThemeMode.entries.toList(), settings.theme, { it.label }) { v ->
                    library.updateSettings { it.copy(theme = v) }
                }
                Choices("字体大小", FontScale.entries.toList(), settings.fontScale, { it.label }) { v ->
                    library.updateSettings { it.copy(fontScale = v) }
                }
                SwitchRow("封面取色", settings.coverColor, detail = "配色跟随播放封面") { v ->
                    library.updateSettings { it.copy(coverColor = v) }
                }
            }
        }
        item(key = "settings-更多", contentType = "settings-section") {
            Section("更多") {
                SectionEntryRow(
                    SettingsSection.Playback.title,
                    detail = listOfNotNull(
                        "外放暂停".takeIf { settings.pauseOnSpeaker },
                        "高解析".takeIf { settings.hiRes },
                        "预加载".takeIf { settings.preloadNext },
                    ).let { if (it.isEmpty()) "全部关闭" else it.joinToString("、") + "已开启" },
                ) { onOpenSection(SettingsSection.Playback) }
                SectionEntryRow(
                    SettingsSection.Lyrics.title,
                    detail = "悬浮歌词" + if (floating.enabled) "开" else "关",
                ) { onOpenSection(SettingsSection.Lyrics) }
                SectionEntryRow(
                    SettingsSection.Library.title,
                    detail = "${libraryState.roots.size} 个文件夹 · 缓存 " +
                        (cacheSizes?.let {
                            android.text.format.Formatter.formatShortFileSize(context, it.first + it.second)
                        } ?: "计算中…"),
                ) { onOpenSection(SettingsSection.Library) }
                SectionEntryRow(
                    SettingsSection.Subpacks.title,
                    detail = run {
                        val subpackState by playback.subpackState.collectAsStateWithLifecycle()
                        val onlineSubState by playback.onlineSubState.collectAsStateWithLifecycle()
                        when {
                            !subpackState.loaded || !onlineSubState.loaded -> "加载中…"
                            else -> listOfNotNull(
                                "本地 ${subpackState.totalWorks} 部".takeIf { subpackState.totalWorks > 0 },
                                "在线 ${onlineSubState.codes.size} 部"
                                    .takeIf { onlineSubState.enabled && onlineSubState.codes.isNotEmpty() },
                            ).joinToString(" · ").ifEmpty { "未导入" }
                        }
                    },
                ) { onOpenSection(SettingsSection.Subpacks) }
                SectionEntryRow(
                    SettingsSection.Diagnostics.title,
                    detail = androidx.compose.runtime.produceState("崩溃日志暂无") {
                        // 组合期不读文件（审计 53）
                        val count = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            com.nlhaiuy.asplayer.diagnostics.CrashLog.logs(context).size
                        }
                        value = if (count == 0) "崩溃日志暂无" else "崩溃日志 $count 次"
                    }.value,
                ) { onOpenSection(SettingsSection.Diagnostics) }
            }
        }
        item(key = "settings-在线", contentType = "settings-section") {
            Section("在线") {
                FilterWordsRows(online, settings)
            }
        }
        item(key = "settings-update", contentType = "settings-section") { Section("更新") { UpdateSettings(playback.updates) { playbackState.playerState.playing } } }
        item(key = "settings-about", contentType = "settings-section") {
            Section("关于") { ThirdPartyLicensesRow() }
        }
    }
}

/** 第三方许可入口（审计 61）：与仓库 THIRD_PARTY_NOTICES.md 同内容要点。 */
@Composable
private fun ThirdPartyLicensesRow() {
    var show by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    SettingRow(
        "第三方许可",
        detail = "Reorderable · libarchive · xz · bzip2",
        onClick = { show = true },
    ) { Chevron() }
    if (show) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { show = false },
            title = { Text("第三方许可") },
            text = {
                Text(
                    "Reorderable（队列拖拽排序）\nApache License 2.0\n\n" +
                        "libarchive 3.8.11（字幕包解压）\nBSD 2-Clause，Copyright Tim Kientzle 及贡献者\n\n" +
                        "XZ Utils / liblzma 5.8.5（7z 解压）\nliblzma 为 public domain\n\n" +
                        "bzip2 1.0.8（解压过滤器）\nbzip2 许可证（BSD 风格），Copyright Julian R. Seward\n\n" +
                        "完整声明见仓库 THIRD_PARTY_NOTICES.md。",
                    Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton({ show = false }, ButtonDefaults.shapes()) { Text(UiStrings.CLOSE) }
            },
        )
    }
}

/** 设置二级页：播放 / 歌词与悬浮歌词 / 资料库（含缓存）/ 诊断。 */
@Composable
fun SettingsSectionScreen(
    section: SettingsSection,
    library: LibraryViewModel,
    playback: PlaybackViewModel,
    onBack: () -> Unit,
    onAddFolder: () -> Unit,
) {
    val floating by PlaybackBus.floating.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val settings = libraryState.settings
    val toggleFloating = rememberFloatingToggle(playback)
    var pickingSubpacks by remember { androidx.compose.runtime.mutableStateOf(false) }
    if (pickingSubpacks) {
        val context = LocalContext.current
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        SubpackFilePicker(
            library, playback,
            onClose = { pickingSubpacks = false },
            onPickFiles = { files ->
                pickingSubpacks = false
                playback.importSubpacks(files)
            },
            onPickUris = { uris ->
                pickingSubpacks = false
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val files = uris.mapNotNull { uri ->
                        val path = Storage.pathOf(uri.toString())
                        if (path != null && java.io.File(path).isFile) {
                            java.io.File(path)
                        } else {
                            // 第三方文件提供方没有真实路径：复制到缓存再导入（分卷需同目录真实文件，不走此路）
                            val name = runCatching {
                                context.contentResolver.query(
                                    uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null,
                                )?.use { if (it.moveToFirst()) it.getString(0) else null }
                            }.getOrNull() ?: "subtitle-pack.zip"
                            val copy = java.io.File(context.cacheDir, name)
                            runCatching {
                                context.contentResolver.openInputStream(uri)?.use { input ->
                                    copy.outputStream().use { input.copyTo(it) }
                                }
                            }.getOrNull()?.let { copy }
                        }
                    }
                    playback.importSubpacks(files)
                }
            },
        )
        return
    }
    Page(section.title, onBack) {
        when (section) {
            SettingsSection.Playback -> {
                item(key = "settings-播放", contentType = "settings-section") {
                    Section("播放") {
                        SwitchRow("外放时暂停", settings.pauseOnSpeaker, detail = "未连耳机时暂停提示") { v ->
                            library.updateSettings { it.copy(pauseOnSpeaker = v) }
                        }
                        SwitchRow("高解析度输出", settings.hiRes, detail = "杂音或无声时关闭") { v ->
                            library.updateSettings { it.copy(hiRes = v) }
                        }
                        SwitchRow("预加载下一首", settings.preloadNext, detail = "提前下载下一首开头") { v ->
                            library.updateSettings { it.copy(preloadNext = v) }
                        }
                    }
                }
            }
            SettingsSection.Lyrics -> {
                item(key = "settings-歌词", contentType = "settings-section") {
                    Section("歌词") {
                        PickRow(
                            "字号",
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
                        SwitchRow("显示", floating.enabled, detail = "在其他应用上层显示") { v ->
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
            }
            SettingsSection.Library -> {
                item(key = "settings-资料库", contentType = "settings-section") {
                    Section("文件夹") {
                        val context = LocalContext.current
                        val access = rememberStorageAccess(library, playback)
                        if (!access.granted && libraryState.roots.any(Storage::isPath)) {
                            SettingRow("文件访问权限", detail = "未授权，无法扫描") {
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
                item(key = "settings-cache", contentType = "settings-section") {
                    CacheSection(library)
                }
            }
            SettingsSection.Subpacks -> {
                item(key = "settings-字幕包", contentType = "settings-section") {
                    SubpackSection(playback) { pickingSubpacks = true }
                }
            }
            SettingsSection.Diagnostics -> {
                item(key = "settings-diagnostics", contentType = "settings-section") {
                    Section("诊断") {
                        CrashLogSection(
                            settings.debugLog,
                            { v -> library.updateSettings { it.copy(debugLog = v) } },
                        )
                    }
                }
            }
        }
    }
}

/** ASMRONE 黑白名单：只支持标签、声优、社团，只在 ASMRONE 生效，随账号同步。 */
@Composable
private fun FilterWordsRows(
    online: OnlineViewModel,
    // 设置只留 LibraryUiState 一份镜像（审计 18），这里读传入的同一份
    settings: com.nlhaiuy.asplayer.data.Settings,
) {
    var editing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Boolean?>(null) } // true 黑名单、false 白名单
    val blockTerms = RuleTerms.parseStored(settings.blockWords)
    val allowTerms = RuleTerms.parseStored(settings.allowWords)
    SettingRow(
        "ASMRONE 黑名单",
        detail = if (blockTerms.isEmpty()) "未设置" else "${blockTerms.size} 条",
        onClick = { editing = true },
    ) { Chevron() }
    SettingRow(
        "ASMRONE 白名单",
        detail = if (allowTerms.isEmpty()) "未设置" else "${allowTerms.size} 条",
        onClick = { editing = false },
    ) { Chevron() }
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
            else -> message = "多个同名，请点联想选择"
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
                    placeholder = { Text("输入标签 / 声优 / 社团名称") },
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
                        "登录后可联想添加",
                        Modifier.padding(top = 8.dp),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    query.isNotEmpty() && catalog == null -> Text(
                        "加载联想中…",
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
                    "仅 ASMRONE 生效，随账号同步；" +
                        if (isBlock) "命中作品不在发现和搜索中显示。"
                        else "命中作品不受黑名单影响。",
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
        dismissButton = { androidx.compose.material3.TextButton(onDismiss, ButtonDefaults.shapes()) { Text(UiStrings.CANCEL) } },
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
        status.lastSuccessAt > 0 -> "上次 " + java.text.SimpleDateFormat(
            "MM-dd HH:mm", java.util.Locale.CHINA
        ).format(java.util.Date(status.lastSuccessAt))
        else -> "未同步"
    }
    // 旧客户端覆写风险无代码解（审计 38）：现行版对未知新格式会中止，
    // 但旧版登录同一账号可能整组覆写云端同步数据，只能明确提醒先更新旧版
    SettingRow("账号同步", detail = "$detail\n旧版登录同一账号可能覆写同步数据，请先更新旧版") {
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
            text = { Text("云端同步数据已损坏。修复会用本机收藏和黑白名单覆盖云端，其他设备未同步的改动会丢失。") },
            confirmButton = {
                androidx.compose.material3.TextButton({
                    online.repairSync(); confirmRepair = false
                }, ButtonDefaults.shapes()) { Text("覆盖修复") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton({ confirmRepair = false }, ButtonDefaults.shapes()) {
                    Text(UiStrings.CANCEL)
                }
            },
        )
    }
}

@Composable
private fun CacheSection(library: LibraryViewModel) {
    val context = LocalContext.current
    var tick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val sizes = rememberCacheSizes(library, tick)
    Section("缓存") {
        fun fmt(bytes: Long) = android.text.format.Formatter.formatShortFileSize(context, bytes)
        SettingRow(
            "占用",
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

/**
 * 字幕包页：本地包导入（zip/rar/7z 含分卷与包中包，可多选）与在线字幕源。
 * 都只在 ASMRONE 生效；优先级手动 > 站内 > 在线人工 > 本地包 > 在线AI，
 * 同一作品多来源并存，可在字幕菜单切换。本地占用与在线缓存分开显示。
 */
@Composable
private fun SubpackSection(playback: PlaybackViewModel, onPick: () -> Unit) {
    val state by playback.subpackState.collectAsStateWithLifecycle()
    val online by playback.onlineSubState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    fun size(bytes: Long): String =
        android.text.format.Formatter.formatShortFileSize(context, bytes)
    Section("字幕包") {
        SettingRow(
            "导入字幕包",
            detail = state.importing?.let { "正在导入 $it…" }
                ?: "zip / rar / 7z，含分卷与包中包，可多选；只在 ASMRONE 生效",
            enabled = state.importing == null,
            onClick = onPick,
        ) { Chevron() }
        if (state.message != null) {
            SettingRow(state.message!!)
        }
        if (!state.loaded) {
            SettingRow("加载中…")
        }
        state.packs.forEach { pack ->
            SettingRow(pack.name, detail = "${pack.works} 部 · ${size(pack.bytes)}") {
                IconButton({ playback.deleteSubpack(pack.id) }, IconButtonDefaults.shapes()) {
                    Icon(painterResource(R.drawable.ic_close_rounded_fill0), "删除字幕包")
                }
            }
        }
        if (state.packs.isNotEmpty()) {
            SettingRow(
                "共 ${state.totalWorks} 部 · 占用 ${size(state.totalBytes)}",
                detail = "同一作品多来源并存，可在字幕菜单切换",
            )
        }
    }
    Section("在线字幕源") {
        SwitchRow(
            "启用",
            online.enabled,
            detail = "按作品在线拉取字幕，下载后缓存；只在 ASMRONE 生效",
        ) { v -> playback.setOnlineSubtitlesEnabled(v) }
        SettingRow(
            "索引",
            detail = when {
                !online.loaded -> "加载中…"
                online.codes.isEmpty() -> online.lastError ?: "尚未拉到索引"
                else -> "AI ${online.aiWorks} 部 · 人工 ${online.manualWorks} 部" +
                    (online.updatedAt.take(10).takeIf { it.isNotEmpty() }
                        ?.let { " · 更新于 $it" } ?: "") +
                    (online.lastError?.let { "\n$it" } ?: "")
            },
        ) {
            TextButton(
                { playback.refreshOnlineSubs() },
                ButtonDefaults.shapes(),
                enabled = online.enabled && !online.refreshing,
            ) { Text(if (online.refreshing) "刷新中…" else "立即刷新") }
        }
        SettingRow(
            "已缓存 ${online.cachedWorks} 部 · 占用 ${size(online.cachedBytes)}",
            detail = "与本地字幕包分开计算，清除不影响本地包",
        ) {
            TextButton(
                { playback.clearOnlineSubCache() },
                ButtonDefaults.shapes(),
                enabled = online.cachedWorks > 0,
            ) { Text("清除缓存") }
        }
    }
}
