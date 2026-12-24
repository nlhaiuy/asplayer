package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.res.painterResource
import com.nlhaiuy.asplayer.R
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameMillis
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.core.Files
import com.nlhaiuy.asplayer.core.Text as TextTools
import com.nlhaiuy.asplayer.core.WorkCode
import com.nlhaiuy.asplayer.data.Storage
import com.nlhaiuy.asplayer.update.ShizukuState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.ui.res.stringResource

internal class StorageAccess(val granted: Boolean, val request: () -> Unit)

/**
 * 存储卷列表：启动预热的缓存首帧同步可用；没预热完时在 IO 枚举，
 * 组合期不走 StorageManager binder（审计 23）。未就绪为 null。
 */
@Composable
internal fun rememberStorageVolumes(): List<Storage.Volume>? {
    val context = LocalContext.current
    val volumes by produceState(Storage.peekVolumes(), context) {
        if (value == null) value = withContext(Dispatchers.IO) { Storage.volumes(context) }
    }
    return volumes
}

/**
 * 选择器初始目录：上次目录存在用它，否则 Download 存在用它，否则卷根。
 * 两次 isDirectory stat 在 IO 线程做（审计 23 残余），且短路——上次目录
 * 有效时不再 stat Download。显示落点与旧组合期同步计算逐项一致。
 */
private fun initialPickerPath(last: String?, volumeDir: File): String =
    (last?.let(::File)?.takeIf { it.isDirectory }
        ?: File(volumeDir, "Download").takeIf { it.isDirectory }
        ?: volumeDir).absolutePath

/** 当前是否能读取存储；从系统设置返回或 Shizuku 授权完成后自动刷新。 */
@Composable
internal fun rememberStorageAccess(library: LibraryViewModel, playback: PlaybackViewModel): StorageAccess {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(Storage.hasAccess(context)) }
    fun refresh() {
        val now = Storage.hasAccess(context)
        if (now && !granted) library.rescan()
        granted = now
    }
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose {}
    }
    SideEffect(playback.updates.grantResult) { refresh() }
    val runtime = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        // 被永久拒绝时系统不再弹窗，只能去设置里打开
        if (ok) refresh() else Storage.openSettings(context)
    }
    return StorageAccess(granted) {
        if (Build.VERSION.SDK_INT >= 30) Storage.openSettings(context)
        else runtime.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}

private data class Folder(val dir: File, val audio: Int, val folders: Int)

private data class Listing(val folders: List<Folder>, val audio: List<String>, val readable: Boolean)

private fun list(dir: File): Listing {
    val files = dir.listFiles() ?: return Listing(emptyList(), emptyList(), false)
    val visible = files.filterNot { it.name.startsWith(".") }
    val folders = visible.filter { it.isDirectory }
        .sortedWith { a, b -> TextTools.naturalOrder.compare(a.name, b.name) }
        .map { folder ->
            val inner = folder.listFiles().orEmpty().filterNot { it.name.startsWith(".") }
            val directories = inner.count { it.isDirectory }
            Folder(folder, inner.count { !it.isDirectory && Files.isAudio(it.name) }, directories)
        }
    val audio = visible.filter { !it.isDirectory && Files.isAudio(it.name) }
        .map { it.name }
        .sortedWith(TextTools.naturalOrder)
    return Listing(folders, audio, true)
}

/** 应用内文件夹选择器：逐级浏览，确认后添加当前文件夹。 */
@Composable
internal fun FolderPicker(library: LibraryViewModel, playback: PlaybackViewModel, onClose: () -> Unit, onSystemPicker: () -> Unit) {
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val access = rememberStorageAccess(library, playback)
    if (!access.granted) {
        AccessRequest(playback, access, onClose, onSystemPicker)
        return
    }
    val volumes = rememberStorageVolumes()
    if (volumes == null) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { AppLoadingIndicator() }
        return
    }
    // 空串 = 初始目录未定：stat 移到 IO（审计 23），定下前显示加载，
    // 不在组合期同步 stat；saveable 恢复出真路径时不重算。
    var path by rememberSaveable { mutableStateOf("") }
    if (path.isEmpty()) {
        LaunchedEffect(volumes) {
            path = withContext(Dispatchers.IO) {
                initialPickerPath(library.pickerDir, volumes.first().dir)
            }
        }
        Box(Modifier.fillMaxSize(), Alignment.Center) { AppLoadingIndicator() }
        return
    }
    val dir = File(path)
    val volume = volumes.firstOrNull { path == it.dir.path || path.startsWith("${it.dir.path}/") } ?: volumes.first()
    val atVolumeRoot = path == volume.dir.path
    val up = { if (atVolumeRoot) onClose() else path = dir.parent ?: volume.dir.path }
    Nav3Back(enabled = !atVolumeRoot, onBack = up)

    // 已经添加的目录（含经系统选择器添加的），用来标记和防止重复扫描
    val added = remember(libraryState.roots) { libraryState.roots.mapNotNull { root -> Storage.pathOf(root)?.let { it to root } }.toMap() }
    val coveredBy = added.entries.firstOrNull { (known, root) ->
        path.startsWith("$known/") || (known == path && Storage.isPath(root))
    }?.key

    val listing by produceState<Pair<String, Listing>?>(null, path) {
        value = path to withContext(Dispatchers.IO) { list(File(path)) }
    }
    val states = rememberSaveableStateHolder()

    Column(Modifier.fillMaxSize()) {
        Header(
            title = if (atVolumeRoot) volume.name else dir.name,
            onBack = up,
            actions = { IconButton(onClose, IconButtonDefaults.shapes()) { Icon(painterResource(R.drawable.ic_close_rounded_fill0), stringResource(R.string.common_close)) } },
        ) {
            VolumeTabs(volumes, volume) { path = it.dir.path }
            Breadcrumbs(volume, path) { path = it }
        }

        AnimatedContent(
            targetState = listing,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            // 与页面下钻统一的转场；层级变浅按返回方向播放，层级深的画在上层
            transitionSpec = {
                val from = initialState?.first?.count { it == '/' } ?: 0
                val to = targetState?.first?.count { it == '/' } ?: 0
                unifiedContentTransform(back = to < from).apply { targetContentZIndex = to.toFloat() }
            },
            contentKey = { it?.first },
            label = "folder",
        ) { shown ->
            // 内容不透明背景
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                if (shown != null) {
                    states.SaveableStateProvider(shown.first) {
                        FolderList(shown.second, added.keys) { path = it.absolutePath }
                    }
                }
            }
        }

        // 底部确认栏
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                val current = listing?.takeIf { it.first == path }?.second
                Text(
                    when {
                        coveredBy == path -> stringResource(R.string.folder_picker_current_1)
                        coveredBy != null -> stringResource(R.string.folder_picker_current_2, File(coveredBy).name)
                        atVolumeRoot -> stringResource(R.string.folder_picker_current_3)
                        current == null -> " "
                        else -> summary(current.audio.size, current.folders.size)
                    },
                    Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Button(
                    onClick = {
                        library.pickerDir = dir.parent
                        library.addFolder(dir)
                        onClose()
                    },
                    enabled = !atVolumeRoot && coveredBy == null && current?.readable == true,
                    modifier = Modifier.fillMaxWidth().height(56.dp), shapes = ButtonDefaults.shapes()) {
                    Icon(painterResource(R.drawable.ic_check_rounded_fill1), null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.folder_picker_current_4), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun summary(audio: Int, folders: Int) = when {
    audio > 0 && folders > 0 -> stringResource(R.string.folder_picker_summary_1, audio, folders)
    audio > 0 -> stringResource(R.string.folder_picker_summary_2, audio)
    folders > 0 -> stringResource(R.string.folder_picker_summary_3, folders)
    else -> stringResource(R.string.folder_picker_summary_4)
}

@Composable
private fun Breadcrumbs(volume: Storage.Volume, path: String, onOpen: (String) -> Unit) {
    val crumbs = remember(volume, path) {
        var current = volume.dir.path
        listOf(volume.name to current) + path.removePrefix(current).split('/').filter { it.isNotEmpty() }.map {
            current = "$current/$it"
            it to current
        }
    }
    // 面包屑层级有限：Row + horizontalScroll 代替 LazyRow（审计 22）。
    // 路径变化滚到末尾：等两帧让新内容布局完、maxValue 更新后再动画，
    // 与旧 animateScrollToItem(末项) 同落点。
    val state = rememberScrollState()
    LaunchedEffect(path) {
        withFrameMillis { }
        withFrameMillis { }
        if (state.maxValue > 0) state.animateScrollTo(state.maxValue)
    }
    Row(
        Modifier.horizontalScroll(state).padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        crumbs.forEachIndexed { index, (name, target) ->
            key(target) {
                val last = index == crumbs.lastIndex
                if (index > 0) {
                    Icon(painterResource(R.drawable.ic_chevron_right_rounded_fill1), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
                }
                Text(
                    name,
                    Modifier.clip(CircleShape).clickable(enabled = !last) { onOpen(target) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (last) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun FolderList(listing: Listing, added: Set<String>, onOpen: (File) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
        if (!listing.readable) {
            item(key = "hint", contentType = "hint") { Hint(stringResource(R.string.folder_picker_folder_list_1)) }
        } else if (listing.folders.isEmpty() && listing.audio.isEmpty()) {
            item(key = "hint", contentType = "hint") { Hint(stringResource(R.string.folder_picker_folder_list_2)) }
        }
        items(listing.folders, key = { it.dir.path }, contentType = { "folder" }) { folder ->
            val work = WorkCode.find(folder.dir.name) != null
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(folder.dir) }
                    .heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 带作品编号的目录高亮显示
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(
                        if (work) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_folder_rounded_fill1),
                        null,
                        tint = if (work) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(folder.dir.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val parts = listOfNotNull(
                        folder.audio.takeIf { it > 0 }?.let { stringResource(R.string.folder_picker_parts_1, it) },
                        folder.folders.takeIf { it > 0 }?.let { stringResource(R.string.folder_picker_parts_2, it) },
                        stringResource(R.string.folder_picker_parts_3).takeIf { folder.dir.path in added },
                    )
                    if (parts.isNotEmpty()) {
                        Text(
                            parts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(painterResource(R.drawable.ic_chevron_right_rounded_fill1), null, tint = MaterialTheme.colorScheme.outline)
            }
        }
        // 音频只作预览，帮助确认是否进对了文件夹
        items(listing.audio, key = { it }, contentType = { "audio" }) { name ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp, 24.dp), Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_audiotrack_rounded_fill1), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline)
                }
                Text(
                    name,
                    Modifier.padding(start = 14.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 存储卷切换：2–4 个卷用连接式标签，更多用横向滚动标签（文件夹/字幕选择共用）。 */
@Composable
private fun VolumeTabs(volumes: List<Storage.Volume>, volume: Storage.Volume, onSelect: (Storage.Volume) -> Unit) {
    if (volumes.size in 2..4) {
        ConnectedTabs(
            volumes.map { it to it.name },
            { it == volume },
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        ) { onSelect(it) }
    } else if (volumes.size > 4) {
        // 卷标 >4 才走此行，数量仍小：Row + horizontalScroll 代替 LazyRow（审计 22）
        Row(
            Modifier.horizontalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            volumes.forEach { vol ->
                key(vol.dir.path) { SonaTab(vol.name, vol == volume) { onSelect(vol) } }
            }
        }
    }
}

private data class FileListing(val folders: List<Folder>, val files: List<String>, val readable: Boolean)

private fun listFiles(dir: File, isFile: (String) -> Boolean): FileListing {
    val files = dir.listFiles() ?: return FileListing(emptyList(), emptyList(), false)
    val visible = files.filterNot { it.name.startsWith(".") }
    val folders = visible.filter { it.isDirectory }
        .sortedWith { a, b -> TextTools.naturalOrder.compare(a.name, b.name) }
        .map { folder ->
            val inner = folder.listFiles().orEmpty().filterNot { it.name.startsWith(".") }
            val directories = inner.count { it.isDirectory }
            Folder(folder, inner.count { !it.isDirectory && isFile(it.name) }, directories)
        }
    val matched = visible.filter { !it.isDirectory && isFile(it.name) }
        .map { it.name }
        .sortedWith(TextTools.naturalOrder)
    return FileListing(folders, matched, true)
}

/**
 * 应用内字幕文件选择器：与文件夹选择同一浏览骨架，只列文件夹与字幕文件
 * （vtt/lrc/srt，与解析口径一致），点文件即选用。无权限时改用系统选择器兜底。
 */
@Composable
internal fun SubtitleFilePicker(
    library: LibraryViewModel,
    playback: PlaybackViewModel,
    onClose: () -> Unit,
    onPick: (File) -> Unit,
) = AppFilePicker(
    library, playback, onClose,
    title = stringResource(R.string.folder_picker_subtitle_file_picker_1),
    message = stringResource(R.string.folder_picker_subtitle_file_picker_2),
    systemMime = "*/*", emptyHint = stringResource(R.string.folder_picker_subtitle_file_picker_3), countNoun = stringResource(R.string.audio_info_file_section_11),
    fileIcon = R.drawable.ic_subtitles_rounded_fill1, isFile = Files::isSubtitle,
    onPick = onPick,
    onPickUri = { uri -> playback.loadManualSubtitle(uri); onClose() },
)

/**
 * 应用内封面图片选择器：同一浏览骨架，只列文件夹与图片文件
 * （jpg/jpeg/png/webp，与 Files.isImage 口径一致），无权限时系统选择器兜底。
 */
@Composable
internal fun CoverFilePicker(
    library: LibraryViewModel,
    playback: PlaybackViewModel,
    onClose: () -> Unit,
    onPick: (android.net.Uri) -> Unit,
) = AppFilePicker(
    library, playback, onClose,
    title = stringResource(R.string.folder_picker_cover_file_picker_1),
    message = stringResource(R.string.folder_picker_cover_file_picker_2),
    systemMime = "image/*", emptyHint = stringResource(R.string.folder_picker_cover_file_picker_3), countNoun = stringResource(R.string.folder_picker_cover_file_picker_4),
    fileIcon = R.drawable.ic_image_rounded_fill1, isFile = Files::isImage,
    onPick = { file -> onPick(android.net.Uri.fromFile(file)) },
    onPickUri = { uri -> onPick(uri); onClose() },
)

/**
 * 应用内字幕包选择器：同一浏览骨架，只列文件夹与压缩包（zip/rar/7z 含分卷），
 * 可多选一次导入；无权限或点「改用系统文件选择器」时走系统多选兜底。
 */
@Composable
internal fun SubpackFilePicker(
    library: LibraryViewModel,
    playback: PlaybackViewModel,
    onClose: () -> Unit,
    onPickFiles: (List<File>) -> Unit,
    onPickUris: (List<android.net.Uri>) -> Unit,
) = AppFilePicker(
    library, playback, onClose,
    title = stringResource(R.string.folder_picker_subpack_file_picker_1),
    message = stringResource(R.string.folder_picker_subpack_file_picker_2),
    systemMime = "*/*", emptyHint = stringResource(R.string.folder_picker_subpack_file_picker_3), countNoun = stringResource(R.string.folder_picker_subpack_file_picker_4),
    fileIcon = R.drawable.ic_folder_open_rounded_fill0,
    isFile = com.nlhaiuy.asplayer.core.SubpackRules::isImportableName,
    onPick = { onPickFiles(listOf(it)) },
    onPickUri = { onPickUris(listOf(it)) },
    multiSelect = true,
    onPickFiles = onPickFiles,
    onPickUris = onPickUris,
)

/** 应用内文件选择共用骨架：卷切换、面包屑、逐级下钻、返回回上级、卷根返回关闭。 */
@Composable
private fun AppFilePicker(
    library: LibraryViewModel,
    playback: PlaybackViewModel,
    onClose: () -> Unit,
    title: String,
    message: String,
    systemMime: String,
    emptyHint: String,
    countNoun: String,
    fileIcon: Int,
    isFile: (String) -> Boolean,
    onPick: (File) -> Unit,
    onPickUri: (android.net.Uri) -> Unit,
    multiSelect: Boolean = false,
    onPickFiles: ((List<File>) -> Unit)? = null,
    onPickUris: ((List<android.net.Uri>) -> Unit)? = null,
) {
    val access = rememberStorageAccess(library, playback)
    // 无权限兜底（与文件夹选择统一）：改用系统文件选择器，选用立即生效；
    // 有权限时优先走下方应用内选择，底部仍留系统选择器入口兜底。
    val systemPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPickUri(uri)
    }
    val systemMultiPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) onPickUris?.invoke(uris)
    }
    val launchSystem = {
        if (multiSelect) systemMultiPicker.launch(arrayOf(systemMime))
        else systemPicker.launch(arrayOf(systemMime))
    }
    if (!access.granted) {
        AccessRequest(
            playback, access, onClose, onSystemPicker = launchSystem,
            title = title,
            message = message,
        )
        return
    }
    // 多选集合以 State 持有者下传：勾选只失效底部栏与被勾行，不整表重组（审计 22）
    val selectedState = remember { mutableStateOf<Set<String>>(emptySet()) }
    val volumes = rememberStorageVolumes()
    if (volumes == null) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { AppLoadingIndicator() }
        return
    }
    // 空串 = 初始目录未定：stat 移到 IO（审计 23），同 FolderPicker。
    val pathState = rememberSaveable { mutableStateOf("") }
    var path by pathState
    if (path.isEmpty()) {
        LaunchedEffect(volumes) {
            path = withContext(Dispatchers.IO) {
                initialPickerPath(library.subtitlePickerDir ?: library.pickerDir, volumes.first().dir)
            }
        }
        Box(Modifier.fillMaxSize(), Alignment.Center) { AppLoadingIndicator() }
        return
    }
    // 稳定回调：勾选触发整页重组时 AppFileList 参数不变、可跳过（审计 22）
    val latestOnPick by rememberUpdatedState(onPick)
    val toggleSelected = remember {
        { full: String ->
            selectedState.value =
                if (full in selectedState.value) selectedState.value - full else selectedState.value + full
        }
    }
    val openDir = remember { { file: File -> pathState.value = file.absolutePath } }
    val pickFile = remember { { file: File -> latestOnPick(file) } }
    val dir = File(path)
    val volume = volumes.firstOrNull { path == it.dir.path || path.startsWith("${it.dir.path}/") } ?: volumes.first()
    val atVolumeRoot = path == volume.dir.path
    val up = { if (atVolumeRoot) onClose() else path = dir.parent ?: volume.dir.path }
    // 覆盖层形态：卷根返回也要拦截关闭，不落到播放器/歌词页返回
    Nav3Back(enabled = true, onBack = up)
    SideEffect(path) { library.subtitlePickerDir = path }

    val listing by produceState<Pair<String, FileListing>?>(null, path) {
        value = path to withContext(Dispatchers.IO) { listFiles(File(path), isFile) }
    }
    val states = rememberSaveableStateHolder()

    Column(Modifier.fillMaxSize()) {
        Header(
            title = if (atVolumeRoot) volume.name else dir.name,
            onBack = up,
            actions = { IconButton(onClose, IconButtonDefaults.shapes()) { Icon(painterResource(R.drawable.ic_close_rounded_fill0), stringResource(R.string.common_close)) } },
        ) {
            VolumeTabs(volumes, volume) { path = it.dir.path }
            Breadcrumbs(volume, path) { path = it }
        }

        AnimatedContent(
            targetState = listing,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                val from = initialState?.first?.count { it == '/' } ?: 0
                val to = targetState?.first?.count { it == '/' } ?: 0
                unifiedContentTransform(back = to < from).apply { targetContentZIndex = to.toFloat() }
            },
            contentKey = { it?.first },
            label = "fileFolder",
        ) { shown ->
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                if (shown != null) {
                    states.SaveableStateProvider(shown.first) {
                        AppFileList(
                            shown.second, emptyHint, countNoun, fileIcon,
                            onOpen = openDir,
                            onPick = pickFile,
                            multiSelect = multiSelect,
                            selectedState = selectedState,
                            onToggle = toggleSelected,
                            dirPath = shown.first,
                        )
                    }
                }
            }
        }
        if (multiSelect) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            ) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                    val selected = selectedState.value
                    // 全选只作用于当前目录的可选文件，其他目录已勾选的保留
                    val currentFiles = listing?.takeIf { it.first == path }?.second?.files
                        ?.map { File(path, it).absolutePath }.orEmpty()
                    val allSelected = currentFiles.isNotEmpty() && currentFiles.all { it in selected }
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (selected.isEmpty()) stringResource(R.string.folder_picker_all_selected_1) else stringResource(R.string.folder_picker_all_selected_2, selected.size),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = {
                                selectedState.value = if (allSelected) selected - currentFiles.toSet()
                                else selected + currentFiles
                            },
                            enabled = currentFiles.isNotEmpty(),
                            shapes = ButtonDefaults.shapes(),
                        ) { Text(if (allSelected) stringResource(R.string.folder_picker_all_selected_3) else stringResource(R.string.folder_picker_all_selected_4)) }
                    }
                    Button(
                        onClick = { onPickFiles?.invoke(selected.map(::File)) },
                        enabled = selected.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().height(56.dp), shapes = ButtonDefaults.shapes(),
                    ) {
                        Icon(painterResource(R.drawable.ic_check_rounded_fill1), null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.folder_picker_all_selected_5), style = MaterialTheme.typography.titleMedium)
                    }
                    TextButton(
                        launchSystem, ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.folder_picker_all_selected_6)) }
                }
            }
        }
    }
}

@Composable
private fun AppFileList(
    listing: FileListing,
    emptyHint: String,
    countNoun: String,
    fileIcon: Int,
    onOpen: (File) -> Unit,
    onPick: (File) -> Unit,
    multiSelect: Boolean = false,
    selectedState: State<Set<String>>,
    onToggle: (String) -> Unit,
    dirPath: String = "",
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
        if (!listing.readable) {
            item(key = "hint", contentType = "hint") { Hint(stringResource(R.string.folder_picker_folder_list_1)) }
        } else if (listing.folders.isEmpty() && listing.files.isEmpty()) {
            item(key = "hint", contentType = "hint") { Hint(emptyHint) }
        }
        items(listing.folders, key = { it.dir.path }, contentType = { "folder" }) { folder ->
            val work = WorkCode.find(folder.dir.name) != null
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(folder.dir) }
                    .heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(
                        if (work) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_folder_rounded_fill1),
                        null,
                        tint = if (work) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(folder.dir.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val parts = listOfNotNull(
                        folder.audio.takeIf { it > 0 }?.let { stringResource(R.string.folder_picker_parts_4, it, countNoun) },
                        folder.folders.takeIf { it > 0 }?.let { stringResource(R.string.folder_picker_parts_2, it) },
                    )
                    if (parts.isNotEmpty()) {
                        Text(
                            parts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(painterResource(R.drawable.ic_chevron_right_rounded_fill1), null, tint = MaterialTheme.colorScheme.outline)
            }
        }
        items(listing.files, key = { it }, contentType = { "file" }) { name ->
            val full = remember(dirPath, name) { File(dirPath, name).absolutePath }
            // 勾选态布尔化：集合变化只失效翻转的那一行（审计 22）
            val checked by remember(full, selectedState) {
                computedStateOf { full in selectedState.value }
            }
            Row(
                Modifier.fillMaxWidth()
                    .clickable { if (multiSelect) onToggle(full) else onPick(File(dirPath, name)) }
                    .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp, 24.dp), Alignment.Center) {
                    Icon(painterResource(fileIcon), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Text(
                    name,
                    Modifier.weight(1f).padding(start = 14.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (multiSelect) {
                    androidx.compose.material3.Checkbox(
                        checked = checked,
                        onCheckedChange = { onToggle(full) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AccessRequest(
    playback: PlaybackViewModel,
    access: StorageAccess,
    onClose: () -> Unit,
    onSystemPicker: (() -> Unit)?,
    title: String = stringResource(R.string.folder_picker_access_request_1),
    message: String = stringResource(R.string.folder_picker_access_request_2),
) {
    val updates = playback.updates
    var waiting by remember { mutableStateOf(false) }
    // 先申请 Shizuku 授权时，拿到后接着完成文件权限
    SideEffect(updates.shizuku) {
        if (waiting && updates.shizuku == ShizukuState.READY) {
            waiting = false
            updates.grantPermissions()
        }
    }
    val name = if (Build.VERSION.SDK_INT >= 30) stringResource(R.string.folder_picker_name_1) else stringResource(R.string.folder_picker_name_2)
    Column(Modifier.fillMaxSize()) {
        Header(title, onClose)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(48.dp))
            Box(
                Modifier.size(112.dp).clip(RoundedCornerShape(36.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_folder_open_rounded_fill0), null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(28.dp))
            Text(stringResource(R.string.folder_picker_name_3, name), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(36.dp))
            val button = Modifier.fillMaxWidth().height(56.dp)
            if (updates.shizuku != ShizukuState.UNAVAILABLE) {
                Button(
                    onClick = {
                        if (updates.shizuku == ShizukuState.READY) {
                            updates.grantPermissions()
                        } else {
                            waiting = true
                            updates.requestShizuku()
                        }
                    },
                    modifier = button, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.folder_picker_button_1), style = MaterialTheme.typography.titleMedium) }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(access.request, ButtonDefaults.shapes(), button) { Text(stringResource(R.string.folder_picker_button_2), style = MaterialTheme.typography.titleMedium) }
            } else {
                Button(access.request, ButtonDefaults.shapes(), button) { Text(stringResource(R.string.folder_picker_button_3), style = MaterialTheme.typography.titleMedium) }
            }
            updates.grantResult?.takeIf { it != stringResource(R.string.folder_picker_button_4) }?.let {
                Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
            if (onSystemPicker != null) {
                Spacer(Modifier.height(8.dp))
                TextButton(onSystemPicker, ButtonDefaults.shapes()) { Text(stringResource(R.string.folder_picker_all_selected_6)) }
            }
        }
    }
}
