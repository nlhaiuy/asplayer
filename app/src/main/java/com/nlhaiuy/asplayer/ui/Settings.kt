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
import androidx.compose.foundation.text.input.clearText
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.collectAsState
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
import com.nlhaiuy.asplayer.data.GlobalThemeSource
import com.nlhaiuy.asplayer.data.PaletteStyleSetting
import com.nlhaiuy.asplayer.data.PlayerThemeSource
import com.nlhaiuy.asplayer.data.ThemeMode
import com.nlhaiuy.asplayer.playback.PlaybackBus
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource

/** 设置二级页：低频组下沉，入口行带摘要；二级页是导航目的地，返回回设置一级页。 */
enum class SettingsSection(val id: String, @androidx.annotation.StringRes val titleRes: Int) {
    Playback("playback", R.string.app_root_source_1),
    Lyrics("lyrics", R.string.settings_title_1),
    Library("library", R.string.settings_title_2),
    Subpacks("subpacks", R.string.settings_title_3),
    Diagnostics("diagnostics", R.string.settings_title_4);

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
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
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
    val floating by PlaybackBus.floating.collectAsState()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val settings = libraryState.settings
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val cacheSizes = rememberCacheSizes(library, 0)
    // 一级页滚动位置由本页持有：进二级页返回后不跳回顶部
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    Page(stringResource(R.string.components_header_actions_2), onBack, listState = listState) {
        item(key = "settings_list_state_1", contentType = "settings-section") {
            Section(stringResource(R.string.settings_list_state_2)) {
                Choices(stringResource(R.string.theme_mode_label), ThemeMode.entries.toList(), settings.theme, { stringResource(it.labelRes) }) { v ->
                    library.updateSettings { it.copy(theme = v) }
                }
                Choices(stringResource(R.string.theme_global_label), GlobalThemeSource.entries.toList(), settings.globalTheme, { stringResource(it.labelRes) }) { v ->
                    library.updateSettings { it.copy(globalTheme = v) }
                }
                if (settings.globalTheme == GlobalThemeSource.SEED) {
                    SeedColorRow(settings.seedColor) { v ->
                        library.updateSettings { it.copy(seedColor = v) }
                    }
                }
                PaletteStyleRow(settings.paletteStyle) { v ->
                    library.updateSettings { it.copy(paletteStyle = v) }
                }
                Choices(stringResource(R.string.theme_player_label), PlayerThemeSource.entries.toList(), settings.playerTheme, { stringResource(it.labelRes) }) { v ->
                    library.updateSettings { it.copy(playerTheme = v) }
                }
                Choices(stringResource(R.string.settings_list_state_4), FontScale.entries.toList(), settings.fontScale, { stringResource(it.labelRes) }) { v ->
                    library.updateSettings { it.copy(fontScale = v) }
                }
            }
        }
        item(key = "settings_list_state_7", contentType = "settings-section") {
            Section(stringResource(R.string.settings_section_features)) {
                SectionEntryRow(
                    stringResource(SettingsSection.Playback.titleRes),
                    detail = listOfNotNull(
                        stringResource(R.string.settings_list_state_8).takeIf { settings.pauseOnSpeaker },
                        stringResource(R.string.settings_list_state_9).takeIf { settings.hiRes },
                        stringResource(R.string.settings_list_state_10).takeIf { settings.preloadNext },
                    ).let { if (it.isEmpty()) stringResource(R.string.settings_list_state_11) else it.joinToString("、") + stringResource(R.string.audio_info_on_audio_devices_removed_10) },
                ) { onOpenSection(SettingsSection.Playback) }
                SectionEntryRow(
                    stringResource(SettingsSection.Lyrics.titleRes),
                    detail = stringResource(R.string.settings_list_state_12) + if (floating.enabled) stringResource(R.string.settings_list_state_13) else stringResource(R.string.settings_list_state_14),
                ) { onOpenSection(SettingsSection.Lyrics) }
                SectionEntryRow(
                    stringResource(SettingsSection.Library.titleRes),
                    detail = stringResource(R.string.settings_list_state_15, libraryState.roots.size) +
                        (cacheSizes?.let {
                            android.text.format.Formatter.formatShortFileSize(context, it.first + it.second)
                        } ?: stringResource(R.string.settings_list_state_16)),
                ) { onOpenSection(SettingsSection.Library) }
                SectionEntryRow(
                    stringResource(SettingsSection.Subpacks.titleRes),
                    detail = run {
                        val subpackState by playback.subpackState.collectAsStateWithLifecycle()
                        val onlineSubState by playback.onlineSubState.collectAsStateWithLifecycle()
                        when {
                            !subpackState.loaded || !onlineSubState.loaded -> stringResource(R.string.crash_logs_text_1)
                            else -> listOfNotNull(
                                stringResource(R.string.settings_online_sub_state_1, subpackState.totalWorks).takeIf { subpackState.totalWorks > 0 },
                                stringResource(R.string.settings_online_sub_state_2, onlineSubState.codes.size)
                                    .takeIf { onlineSubState.enabled && onlineSubState.codes.isNotEmpty() },
                            ).joinToString(" · ").ifEmpty { stringResource(R.string.settings_online_sub_state_3) }
                        }
                    },
                ) { onOpenSection(SettingsSection.Subpacks) }
                SectionEntryRow(
                    stringResource(SettingsSection.Diagnostics.titleRes),
                    detail = androidx.compose.runtime.produceState(stringResource(R.string.crash_logs_detail_4)) {
                        // 组合期不读文件（审计 53）
                        val count = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            com.nlhaiuy.asplayer.diagnostics.CrashLog.logs(context).size
                        }
                        value = if (count == 0) resources.getString(R.string.crash_logs_detail_4) else resources.getString(R.string.settings_count_1, count)
                    }.value,
                ) { onOpenSection(SettingsSection.Diagnostics) }
            }
        }
        item(key = "settings_count_2", contentType = "settings-section") {
            Section(stringResource(R.string.settings_section_account)) {
                FilterWordsRows(online, settings)
            }
        }
        item(key = "settings-update", contentType = "settings-section") { Section(stringResource(R.string.settings_count_4)) { UpdateSettings(playback.updates) { playbackState.playerState.playing } } }
        item(key = "settings-about", contentType = "settings-section") {
            Section(stringResource(R.string.settings_count_5)) { ThirdPartyLicensesRow() }
        }
    }
}

/**
 * 种子色色板分组：现有 Material 八色保留对照，另加 Radix Colors（step 9）、
 * Tailwind CSS（600 档）、Catppuccin Latte 强调色三套预设代表色。
 * 色值出处与许可证见 THIRD_PARTY_NOTICES.md；选中即时生效预览整套配色。
 */
@Composable
private fun SeedColorRow(selected: Int, onSelect: (Int) -> Unit) {
    val groups: List<Pair<Int, List<Pair<Int, String>>>> = listOf(
        R.string.theme_seed_group_material to listOf(
            0xFF6750A4.toInt() to stringResource(R.string.theme_seed_purple),
            0xFF1565C0.toInt() to stringResource(R.string.theme_seed_blue),
            0xFF00838F.toInt() to stringResource(R.string.theme_seed_teal),
            0xFF2E7D32.toInt() to stringResource(R.string.theme_seed_green),
            0xFFE65100.toInt() to stringResource(R.string.theme_seed_orange),
            0xFFC62828.toInt() to stringResource(R.string.theme_seed_red),
            0xFFAD1457.toInt() to stringResource(R.string.theme_seed_pink),
            0xFF546E7A.toInt() to stringResource(R.string.theme_seed_slate),
        ),
        // Radix Colors step 9（实色档）
        R.string.theme_seed_group_radix to listOf(
            0xFFE54D2E.toInt() to "Tomato", 0xFFE5484D.toInt() to "Red",
            0xFFE93D82.toInt() to "Crimson", 0xFFD6409F.toInt() to "Pink",
            0xFF8E4EC6.toInt() to "Purple", 0xFF6E56CF.toInt() to "Violet",
            0xFF5B5BD6.toInt() to "Iris", 0xFF3E63DD.toInt() to "Indigo",
            0xFF0090FF.toInt() to "Blue", 0xFF00A2C7.toInt() to "Cyan",
            0xFF12A594.toInt() to "Teal", 0xFF30A46C.toInt() to "Green",
            0xFFF76B15.toInt() to "Orange", 0xFFFFB224.toInt() to "Amber",
        ),
        // Tailwind CSS 600 档
        R.string.theme_seed_group_tailwind to listOf(
            0xFFDC2626.toInt() to "Red", 0xFFEA580C.toInt() to "Orange",
            0xFFD97706.toInt() to "Amber", 0xFF65A30D.toInt() to "Lime",
            0xFF16A34A.toInt() to "Green", 0xFF059669.toInt() to "Emerald",
            0xFF0D9488.toInt() to "Teal", 0xFF0891B2.toInt() to "Cyan",
            0xFF0284C7.toInt() to "Sky", 0xFF2563EB.toInt() to "Blue",
            0xFF4F46E5.toInt() to "Indigo", 0xFF7C3AED.toInt() to "Violet",
            0xFFDB2777.toInt() to "Pink", 0xFFE11D48.toInt() to "Rose",
        ),
        // Catppuccin Latte 强调色（浅色口味，深浅生成都适用）
        R.string.theme_seed_group_catppuccin to listOf(
            0xFFDC8A78.toInt() to "Rosewater", 0xFFDD7878.toInt() to "Flamingo",
            0xFFEA76CB.toInt() to "Pink", 0xFF8839EF.toInt() to "Mauve",
            0xFFD20F39.toInt() to "Red", 0xFFE64553.toInt() to "Maroon",
            0xFFFE640B.toInt() to "Peach", 0xFFDF8E1D.toInt() to "Yellow",
            0xFF40A02B.toInt() to "Green", 0xFF179299.toInt() to "Teal",
            0xFF04A5E5.toInt() to "Sky", 0xFF209FB5.toInt() to "Sapphire",
            0xFF1E66F5.toInt() to "Blue", 0xFF7287FD.toInt() to "Lavender",
        ),
    )
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            stringResource(R.string.theme_seed_label),
            Modifier.padding(bottom = 4.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
        groups.forEach { (groupRes, seeds) ->
            Text(
                stringResource(groupRes),
                Modifier.padding(top = 8.dp, bottom = 6.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                seeds.forEach { (argb, name) ->
                    val circle = androidx.compose.foundation.shape.CircleShape
                    Box(
                        Modifier.size(36.dp)
                            .then(
                                if (argb == selected) {
                                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, circle)
                                        .padding(3.dp)
                                } else Modifier
                            )
                            .background(androidx.compose.ui.graphics.Color(argb), circle)
                            .clickable { onSelect(argb) }
                            .semantics { contentDescription = name },
                        contentAlignment = androidx.compose.ui.Alignment.Center,
                    ) {
                        if (argb == selected) {
                            Icon(
                                painterResource(R.drawable.ic_check_rounded_fill1),
                                contentDescription = null,
                                tint = androidx.compose.ui.graphics.Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 调色板风格选择：自适应（现行语义）+ Material 官方九种 PaletteStyle。
 * 作用于固定种子色与封面取色生成，壁纸动态色不受影响；选择即时生效。
 */
@Composable
private fun PaletteStyleRow(selected: PaletteStyleSetting, onSelect: (PaletteStyleSetting) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            stringResource(R.string.theme_palette_label),
            Modifier.padding(bottom = 8.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PaletteStyleSetting.entries.forEach { style ->
                androidx.compose.material3.FilterChip(
                    selected = style == selected,
                    onClick = { onSelect(style) },
                    label = { Text(stringResource(style.labelRes)) },
                )
            }
        }
    }
}

/** 第三方许可入口（审计 61）：与仓库 THIRD_PARTY_NOTICES.md 同内容要点。 */
@Composable
private fun ThirdPartyLicensesRow() {
    var show by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    SettingRow(
        stringResource(R.string.settings_show_1),
        detail = "Reorderable · libarchive · xz · bzip2 · Radix · Tailwind · Catppuccin",
        onClick = { show = true },
    ) { Chevron() }
    if (show) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { show = false },
            title = { Text(stringResource(R.string.settings_show_1)) },
            text = {
                Text(
                    stringResource(R.string.settings_show_2) +
                        stringResource(R.string.settings_show_3) +
                        stringResource(R.string.settings_show_4) +
                        stringResource(R.string.settings_show_5) +
                        stringResource(R.string.settings_show_7) +
                        stringResource(R.string.settings_show_6),
                    Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton({ show = false }, ButtonDefaults.shapes()) { Text(stringResource(R.string.common_close)) }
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
    val floating by PlaybackBus.floating.collectAsState()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val settings = libraryState.settings
    val toggleFloating = rememberFloatingToggle(playback)
    var pickingSubpacks by remember { androidx.compose.runtime.mutableStateOf(false) }
    // 字幕包明细表是字幕包页的下一级：页内状态，返回先回字幕包页
    var showSubpackTable by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableStateOf(false)
    }
    Nav3Back(enabled = showSubpackTable && section == SettingsSection.Subpacks) {
        showSubpackTable = false
    }
    if (pickingSubpacks) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val resources = androidx.compose.ui.platform.LocalResources.current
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
    Page(
        if (showSubpackTable && section == SettingsSection.Subpacks) {
            stringResource(R.string.subpack_table_title)
        } else {
            stringResource(section.titleRes)
        },
        if (showSubpackTable && section == SettingsSection.Subpacks) {
            ({ showSubpackTable = false })
        } else {
            onBack
        },
    ) {
        when (section) {
            SettingsSection.Playback -> {
                item(key = "settings_copy_1", contentType = "settings-section") {
                    Section(stringResource(R.string.app_root_source_1)) {
                        SwitchRow(stringResource(R.string.settings_copy_2), settings.pauseOnSpeaker, detail = stringResource(R.string.settings_copy_3)) { v ->
                            library.updateSettings { it.copy(pauseOnSpeaker = v) }
                        }
                        SwitchRow(stringResource(R.string.settings_copy_4), settings.hiRes, detail = stringResource(R.string.settings_copy_5)) { v ->
                            library.updateSettings { it.copy(hiRes = v) }
                        }
                        SwitchRow(stringResource(R.string.settings_copy_6), settings.preloadNext, detail = stringResource(R.string.settings_copy_7)) { v ->
                            library.updateSettings { it.copy(preloadNext = v) }
                        }
                    }
                }
            }
            SettingsSection.Lyrics -> {
                item(key = "settings_copy_8", contentType = "settings-section") {
                    Section(stringResource(R.string.settings_copy_9)) {
                        PickRow(
                            stringResource(R.string.settings_list_state_4),
                            listOf(18, 22, 28),
                            settings.lyricSize,
                            { if (it == 18) stringResource(R.string.store_factor_1) else if (it == 22) stringResource(R.string.settings_copy_10) else stringResource(R.string.store_factor_3) },
                        ) { v -> library.updateSettings { it.copy(lyricSize = v) } }
                        SwitchRow(stringResource(R.string.settings_copy_11), settings.keepScreenOn) { v ->
                            library.updateSettings { it.copy(keepScreenOn = v) }
                        }
                    }
                }
                item(key = "settings_copy_12", contentType = "settings-section") {
                    Section(stringResource(R.string.settings_list_state_12)) {
                        SwitchRow(stringResource(R.string.settings_copy_13), floating.enabled, detail = stringResource(R.string.settings_copy_14)) { v ->
                            toggleFloating(v)
                        }
                        PickRow(stringResource(R.string.settings_list_state_4), listOf(14, 16, 18, 20, 22, 24, 28), floating.textSize, { "$it" }) { v ->
                            library.updateFloating { it.copy(textSize = v) }
                        }
                        PickRow(
                            stringResource(R.string.settings_copy_15),
                            listOf(0, 1, 2, 3, 4),
                            floating.color,
                            { listOf(stringResource(R.string.settings_copy_16), stringResource(R.string.settings_copy_17), stringResource(R.string.settings_copy_18), stringResource(R.string.settings_copy_19), stringResource(R.string.settings_copy_20))[it] },
                        ) { v -> library.updateFloating { it.copy(color = v) } }
                        PickRow(stringResource(R.string.settings_copy_21), listOf(100, 85, 70, 55), floating.alpha, { "$it%" }) { v ->
                            library.updateFloating { it.copy(alpha = v) }
                        }
                        SwitchRow(stringResource(R.string.settings_copy_22), floating.locked, detail = stringResource(R.string.settings_copy_23)) { locked ->
                            library.updateFloating { it.copy(locked = locked) }
                        }
                        SettingRow(stringResource(R.string.settings_copy_24), onClick = { library.updateFloating { it.copy(y = -1) } })
                    }
                }
            }
            SettingsSection.Library -> {
                item(key = "settings_copy_25", contentType = "settings-section") {
                    Section(stringResource(R.string.settings_copy_26)) {
                        val access = rememberStorageAccess(library, playback)
                        if (!access.granted && libraryState.roots.any(Storage::isPath)) {
                            SettingRow(stringResource(R.string.settings_access_1), detail = stringResource(R.string.settings_access_2)) {
                                TextButton(access.request, ButtonDefaults.shapes()) { Text(stringResource(R.string.settings_access_3)) }
                            }
                        }
                        val volumes = rememberStorageVolumes()
                        libraryState.roots.forEach { root ->
                            val path = Storage.pathOf(root)
                            val shown = path?.let { Storage.display(it, volumes.orEmpty()) }
                            SettingRow(path?.substringAfterLast('/') ?: Uri.decode(root).substringAfterLast(':'), detail = shown) {
                                IconButton({ library.removeRoot(root) }, IconButtonDefaults.shapes()) { Icon(painterResource(R.drawable.ic_close_rounded_fill0), stringResource(R.string.settings_shown_1)) }
                            }
                        }
                        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onAddFolder, ButtonDefaults.shapes()) { Text(stringResource(R.string.folder_picker_access_request_1)) }
                            OutlinedButton(library::rescan, ButtonDefaults.shapes(), enabled = !libraryState.scanning) {
                                Text(if (libraryState.scanning) stringResource(R.string.library_recent_4) else stringResource(R.string.settings_shown_2))
                            }
                        }
                    }
                }
                item(key = "settings-cache", contentType = "settings-section") {
                    CacheSection(library)
                }
            }
            SettingsSection.Subpacks -> {
                if (showSubpackTable) {
                    item(key = "subpack-table", contentType = "settings-section") {
                        SubpackTableSection(playback)
                    }
                } else {
                    item(key = "settings_shown_3", contentType = "settings-section") {
                        SubpackSection(
                            playback,
                            onPick = { pickingSubpacks = true },
                            onOpenTable = { showSubpackTable = true },
                        )
                    }
                }
            }
            SettingsSection.Diagnostics -> {
                item(key = "settings-diagnostics", contentType = "settings-section") {
                    Section(stringResource(R.string.settings_title_4)) {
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
        stringResource(R.string.settings_allow_terms_1),
        detail = if (blockTerms.isEmpty()) stringResource(R.string.settings_allow_terms_2) else stringResource(R.string.settings_allow_terms_3, blockTerms.size),
        onClick = { editing = true },
    ) { Chevron() }
    SettingRow(
        stringResource(R.string.settings_allow_terms_4),
        detail = if (allowTerms.isEmpty()) stringResource(R.string.settings_allow_terms_2) else stringResource(R.string.settings_allow_terms_3, allowTerms.size),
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
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val state by online.uiState.collectAsStateWithLifecycle()
    androidx.compose.runtime.SideEffect(state.account) { online.loadCatalog() }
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
            message = resources.getString(R.string.settings_add_1)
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
            message = if (state.account == null) resources.getString(R.string.settings_typed_1) else resources.getString(R.string.settings_typed_2)
            return
        }
        val matches = RuleTerms.resolveTyped(catalog, typed)
        when (matches.size) {
            0 -> message = resources.getString(R.string.settings_matches_1, typed)
            1 -> add(matches[0])
            else -> message = resources.getString(R.string.settings_matches_2)
        }
    }

    val query = input.text.toString().trim()
    // 联想全目录扫描只在目录/输入/已选变化时跑，弹窗其他状态变化不重扫
    val suggestions = remember(catalog, query, selected) {
        if (query.isEmpty() || catalog == null) emptyList() else {
            val chosen = selected.map { it.key }.toSet()
            OnlineKinds.suggest(
                catalog.filter { it.id.isNotBlank() && "${it.kind}#${it.id}" !in chosen },
                query,
                4,
            ).map { Triple(it.kind, it.name, it.id) }
        }
    }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isBlock) stringResource(R.string.settings_allow_terms_1) else stringResource(R.string.settings_allow_terms_4)) },
        text = {
            // 键盘弹起时对话框可用高度变小：整块可滚动，芯片与说明不会被挤没
            androidx.compose.foundation.layout.Column(
                Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
            ) {
                if (selected.isEmpty()) {
                    Text(
                        stringResource(R.string.settings_allow_terms_2),
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        selected.forEach { term ->
                            // 已选条目是 input 芯片语义：官方 InputChip Expressive 形变，
                            // 颜色按类型覆盖 tonal 保留标签/声优/社团分色，点芯片或叉删除
                            val container = kindContainer(term.kind)
                            androidx.compose.runtime.CompositionLocalProvider(
                                androidx.compose.material3.LocalMinimumInteractiveComponentSize provides androidx.compose.ui.unit.Dp.Unspecified,
                            ) {
                                androidx.compose.material3.InputChip(
                                    selected = true,
                                    onClick = {
                                        selected = RuleTerms.remove(selected, term)
                                        message = null
                                    },
                                    label = { Text("${kindLabel(term.kind)} · ${displayName(term)}", maxLines = 1) },
                                    shapes = androidx.compose.material3.InputChipDefaults.shapes(),
                                    trailingIcon = {
                                        Icon(painterResource(R.drawable.ic_close_rounded_fill0), stringResource(R.string.common_delete), Modifier.size(16.dp))
                                    },
                                    colors = androidx.compose.material3.InputChipDefaults.inputChipColors(
                                        containerColor = container,
                                        labelColor = MaterialTheme.colorScheme.onSurface,
                                        trailingIconColor = MaterialTheme.colorScheme.onSurface,
                                        selectedContainerColor = container,
                                        selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                                        selectedTrailingIconColor = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    border = null,
                                )
                            }
                        }
                    }
                }
                val inputFocus = remember { FocusRequester() }
                androidx.compose.material3.OutlinedTextField(
                    state = input,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp).focusRequester(inputFocus),
                    // 与分区搜索框一致：有内容才显示清空叉，点叉只清输入不关弹窗
                    trailingIcon = if (input.text.isEmpty()) null else ({
                        IconButton({ input.clearText(); inputFocus.requestFocus() }, IconButtonDefaults.shapes()) {
                            Icon(painterResource(R.drawable.ic_close_rounded_fill0), stringResource(R.string.search_clear))
                        }
                    }),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    placeholder = { Text(stringResource(R.string.settings_chosen_1)) },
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
                        stringResource(R.string.settings_chosen_2),
                        Modifier.padding(top = 8.dp),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    query.isNotEmpty() && catalog == null -> Text(
                        stringResource(R.string.online_hint_2),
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
                    stringResource(R.string.settings_chosen_3) +
                        if (isBlock) stringResource(R.string.settings_chosen_4)
                        else stringResource(R.string.settings_chosen_5),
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
            }, ButtonDefaults.shapes()) { Text(stringResource(R.string.online_text_7)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onDismiss, ButtonDefaults.shapes()) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** 账号同步状态：上次成功/失败原因，手动同步；云端分片损坏时提供确认修复入口。 */
@Composable
private fun SyncStatusRow(online: OnlineViewModel) {
    val status by online.syncStatus.collectAsState()
    var confirmRepair by remember { androidx.compose.runtime.mutableStateOf(false) }
    val detail = when {
        status.syncing -> stringResource(R.string.settings_detail_1)
        status.lastError != null -> status.lastError
        status.lastSuccessAt > 0 -> stringResource(R.string.settings_detail_2) + java.text.SimpleDateFormat(
            "MM-dd HH:mm", java.util.Locale.CHINA
        ).format(java.util.Date(status.lastSuccessAt))
        else -> stringResource(R.string.settings_detail_3)
    }
    SettingRow(stringResource(R.string.settings_detail_4), detail = detail) {
        if (status.needsRepair) {
            TextButton({ confirmRepair = true }, ButtonDefaults.shapes()) { Text(stringResource(R.string.settings_detail_6)) }
        } else {
            TextButton({ online.manualSync() }, ButtonDefaults.shapes(), enabled = !status.syncing) {
                Text(stringResource(R.string.settings_detail_7))
            }
        }
    }
    if (confirmRepair) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmRepair = false },
            title = { Text(stringResource(R.string.settings_detail_8)) },
            text = { Text(stringResource(R.string.settings_detail_9)) },
            confirmButton = {
                androidx.compose.material3.TextButton({
                    online.repairSync(); confirmRepair = false
                }, ButtonDefaults.shapes()) { Text(stringResource(R.string.settings_detail_10)) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton({ confirmRepair = false }, ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun CacheSection(library: LibraryViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    var tick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val sizes = rememberCacheSizes(library, tick)
    Section(stringResource(R.string.all_sites_search_result_1)) {
        fun fmt(bytes: Long) = android.text.format.Formatter.formatShortFileSize(context, bytes)
        SettingRow(
            stringResource(R.string.settings_fmt_1),
            detail = sizes?.let { stringResource(R.string.settings_fmt_2, fmt(it.first), fmt(it.second)) } ?: stringResource(R.string.settings_list_state_16),
        ) {
            TextButton({
                coil3.SingletonImageLoader.get(context).memoryCache?.clear()
                // 清磁盘缓存走 IO 协程，不再裸 Thread+Handler 回主线程（审计 23）；
                // 阻塞式 clear 不响应取消，离开页面也会清完，tick 写快照状态可跨线程
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    coil3.SingletonImageLoader.get(context).diskCache?.clear()
                    library.clearAudioCache(context)
                    tick++
                }
            }, ButtonDefaults.shapes()) { Text(stringResource(R.string.settings_fmt_3)) }
        }
    }
}

/**
 * 字幕包页：本地包导入（zip/rar/7z 含分卷与包中包，可多选）与在线字幕源。
 * 都只在 ASMRONE 生效；优先级手动 > 站内 > 在线人工 > 本地包 > 在线AI，
 * 同一作品多来源并存，可在字幕菜单切换。本地占用与在线缓存分开显示。
 */
@Composable
private fun SubpackSection(
    playback: PlaybackViewModel,
    onPick: () -> Unit,
    onOpenTable: () -> Unit,
) {
    val state by playback.subpackState.collectAsStateWithLifecycle()
    val online by playback.onlineSubState.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    fun size(bytes: Long): String =
        android.text.format.Formatter.formatShortFileSize(context, bytes)
    Section(stringResource(R.string.settings_title_3)) {
        SettingRow(
            stringResource(R.string.settings_size_1),
            detail = state.importing?.let { stringResource(R.string.settings_size_2, it) }
                ?: stringResource(R.string.settings_size_3),
            enabled = state.importing == null,
            onClick = onPick,
        ) { Chevron() }
        if (state.message != null) {
            SettingRow(state.message!!)
        }
        if (!state.loaded) {
            SettingRow(stringResource(R.string.crash_logs_text_1))
        }
        // 包明细与导入结果在下一级表格页，这里只留入口与汇总
        SettingRow(
            stringResource(R.string.subpack_table_title),
            detail = if (state.packs.isEmpty()) {
                stringResource(R.string.subpack_table_empty)
            } else {
                stringResource(R.string.settings_size_6, state.totalWorks, size(state.totalBytes))
            },
            enabled = state.packs.isNotEmpty() || state.lastImport.isNotEmpty(),
            onClick = onOpenTable,
        ) { Chevron() }
    }
    Section(stringResource(R.string.lyrics_manual_selected_3)) {
        SwitchRow(
            stringResource(R.string.settings_size_8),
            online.enabled,
            detail = stringResource(R.string.settings_size_9),
        ) { v -> playback.setOnlineSubtitlesEnabled(v) }
        SettingRow(
            stringResource(R.string.settings_size_10),
            detail = when {
                !online.loaded -> stringResource(R.string.crash_logs_text_1)
                online.codes.isEmpty() -> online.lastError ?: stringResource(R.string.settings_size_11)
                else -> stringResource(R.string.settings_size_12, online.aiWorks, online.manualWorks) +
                    (online.updatedAt.take(10).takeIf { it.isNotEmpty() }
                        ?.let { stringResource(R.string.settings_size_13, it) } ?: "") +
                    (online.lastError?.let { "\n$it" } ?: "")
            },
        ) {
            TextButton(
                { playback.refreshOnlineSubs() },
                ButtonDefaults.shapes(),
                enabled = online.enabled && !online.refreshing,
            ) { Text(if (online.refreshing) stringResource(R.string.settings_size_14) else stringResource(R.string.settings_size_15)) }
        }
        SettingRow(
            stringResource(R.string.settings_size_16, online.cachedWorks, size(online.cachedBytes)),
            detail = stringResource(R.string.settings_size_17),
        ) {
            TextButton(
                { playback.clearOnlineSubCache() },
                ButtonDefaults.shapes(),
                enabled = online.cachedWorks > 0,
            ) { Text(stringResource(R.string.settings_fmt_3)) }
        }
    }
}

/**
 * 字幕包明细表（字幕包页下一级）：固定列宽网格，表头与每行共用同一列定义
 * （[SubpackTableRowLayout]），数字列右对齐同基线；最近一次导入的失败/丢弃
 * 计数在包名下，逐项明细可展开，整包失败单独成行。行内删除单个包，
 * 底部总计与全部删除（确认弹窗，不影响在线缓存）。
 */
private val SubpackColWorks = 40.dp
private val SubpackColFiles = 48.dp
private val SubpackColBytes = 68.dp
private val SubpackColDelete = 40.dp

@Composable
private fun SubpackTableSection(playback: PlaybackViewModel) {
    val state by playback.subpackState.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    fun size(bytes: Long): String =
        android.text.format.Formatter.formatShortFileSize(context, bytes)
    var confirmDeleteAll by remember { androidx.compose.runtime.mutableStateOf(false) }
    val importByName = state.lastImport.filter { it.error == null }.associateBy { it.name }
    val failedRows = state.lastImport.filter { it.error != null }
    // 页标题已是「字幕包明细」，组标题不再重复
    Section(null) {
        SubpackTableRowLayout(
            name = {
                Text(
                    stringResource(R.string.subpack_col_name),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            },
            works = stringResource(R.string.subpack_col_works),
            files = stringResource(R.string.subpack_col_files),
            bytes = stringResource(R.string.subpack_col_bytes),
            header = true,
            trailing = {},
        )
        androidx.compose.material3.HorizontalDivider(
            Modifier.padding(start = 16.dp, end = 8.dp),
        )
        if (state.packs.isEmpty() && failedRows.isEmpty()) {
            SettingRow(stringResource(R.string.subpack_table_empty))
        }
        state.packs.forEachIndexed { index, pack ->
            if (index > 0) {
                androidx.compose.material3.HorizontalDivider(
                    Modifier.padding(start = 16.dp, end = 8.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
            }
            val imp = importByName[pack.name]
            SubpackTableRowLayout(
                name = { SubpackPackName(pack.name, imp) },
                works = "${pack.works}",
                files = "${pack.files}",
                bytes = size(pack.bytes),
                trailing = {
                    // 删除钮与表头占位同宽 40dp，列位不因最小触摸尺寸漂移
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.material3.LocalMinimumInteractiveComponentSize provides
                            androidx.compose.ui.unit.Dp.Unspecified,
                    ) {
                        IconButton(
                            { playback.deleteSubpack(pack.id) },
                            IconButtonDefaults.shapes(),
                            modifier = Modifier.size(SubpackColDelete),
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_close_rounded_fill0),
                                stringResource(R.string.settings_size_5),
                                Modifier.size(20.dp),
                            )
                        }
                    }
                },
            )
        }
        failedRows.forEach { row ->
            androidx.compose.material3.HorizontalDivider(
                Modifier.padding(start = 16.dp, end = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )
            SubpackTableRowLayout(
                name = {
                    Column {
                        Text(row.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            row.error.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                works = "—",
                files = "—",
                bytes = "—",
                trailing = {},
            )
        }
        if (state.packs.isNotEmpty()) {
            androidx.compose.material3.HorizontalDivider(
                Modifier.padding(start = 16.dp, end = 8.dp),
            )
            SubpackTableRowLayout(
                name = {
                    Text(
                        stringResource(R.string.subpack_table_total),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                works = "${state.totalWorks}",
                files = "${state.packs.sumOf { it.files }}",
                bytes = size(state.totalBytes),
                trailing = {},
            )
            // 总计说明整行小字，不占包名列宽
            Text(
                stringResource(R.string.settings_size_7),
                Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)) {
                OutlinedButton(
                    { confirmDeleteAll = true },
                    ButtonDefaults.shapes(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text(stringResource(R.string.subpack_delete_all)) }
            }
        }
    }
    if (confirmDeleteAll) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            title = { Text(stringResource(R.string.subpack_delete_all)) },
            text = {
                Text(
                    stringResource(
                        R.string.subpack_delete_all_confirm,
                        state.packs.size, state.totalWorks, size(state.totalBytes),
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    { playback.deleteAllSubpacks(); confirmDeleteAll = false },
                    ButtonDefaults.shapes(),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = {
                TextButton({ confirmDeleteAll = false }, ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

/**
 * 明细表一行：包名列自适应，部/文件/占用固定列宽右对齐，删除列固定 40dp。
 * 表头、数据行、失败行、总计行全走这一布局，列位天然一致。
 */
@Composable
private fun SubpackTableRowLayout(
    name: @Composable () -> Unit,
    works: String,
    files: String,
    bytes: String,
    header: Boolean = false,
    trailing: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { name() }
        TableCell(works, Modifier.width(SubpackColWorks), header)
        TableCell(files, Modifier.width(SubpackColFiles), header)
        TableCell(bytes, Modifier.width(SubpackColBytes), header)
        Box(Modifier.width(SubpackColDelete), contentAlignment = androidx.compose.ui.Alignment.Center) {
            trailing()
        }
    }
}

/** 包名列：包名 + 最近导入的失败/丢弃计数（只列非零）+ 可展开的逐项失败明细。 */
@Composable
private fun SubpackPackName(
    packName: String,
    imp: com.nlhaiuy.asplayer.data.SubpackImportRow?,
) {
    Column {
        Text(packName, style = MaterialTheme.typography.bodyMedium)
        if (imp != null) {
            val parts = mutableListOf<String>()
            if (imp.dropped > 0) parts += stringResource(R.string.subpack_count_dropped, imp.dropped)
            if (imp.encrypted > 0) parts += stringResource(R.string.subpack_count_encrypted, imp.encrypted)
            if (imp.failed > 0) parts += stringResource(R.string.subpack_count_failed, imp.failed)
            if (imp.unchanged > 0) parts += stringResource(R.string.subpack_count_unchanged, imp.unchanged)
            if (parts.isNotEmpty()) {
                Text(
                    parts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (imp.failed > 0) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            if (imp.failures.isNotEmpty()) {
                // 失败项少时默认展开，多时收起免得整页被明细顶满
                var expanded by androidx.compose.runtime.saveable.rememberSaveable(
                    packName, imp.failures.size,
                ) { androidx.compose.runtime.mutableStateOf(imp.failures.size <= 20) }
                Text(
                    stringResource(R.string.subpack_failure_detail, imp.failures.size),
                    Modifier.clickable { expanded = !expanded }.padding(vertical = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (expanded) {
                    imp.failures.forEach { failure ->
                        Text(
                            "${failure.name} — ${failure.reason}",
                            Modifier.padding(start = 8.dp, top = 1.dp, bottom = 1.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val totalFailures = imp.dropped + imp.encrypted + imp.failed
                    if (totalFailures > imp.failures.size) {
                        Text(
                            stringResource(
                                R.string.subpack_failure_more,
                                totalFailures - imp.failures.size,
                            ),
                            Modifier.padding(start = 8.dp, top = 1.dp, bottom = 1.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** 明细表数字单元格：固定列宽内右对齐，等宽数字，表头弱化。 */
@Composable
private fun TableCell(text: String, modifier: Modifier, header: Boolean = false) {
    val style = if (header) {
        MaterialTheme.typography.labelMedium
    } else {
        MaterialTheme.typography.bodyMedium
    }
    Text(
        text,
        modifier,
        style = style.copy(fontFeatureSettings = "tnum"),
        color = if (header) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        textAlign = androidx.compose.ui.text.style.TextAlign.End,
        maxLines = 1,
    )
}
