package com.nlhaiuy.asplayer.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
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
import androidx.compose.runtime.LaunchedEffect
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

internal class StorageAccess(val granted: Boolean, val request: () -> Unit)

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
    LaunchedEffect(playback.updates.grantResult) { refresh() }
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
    val context = LocalContext.current
    val volumes = remember { Storage.volumes(context) }
    var path by rememberSaveable {
        val last = library.pickerDir?.let(::File)?.takeIf { it.isDirectory }
        val download = File(volumes.first().dir, "Download").takeIf { it.isDirectory }
        mutableStateOf((last ?: download ?: volumes.first().dir).absolutePath)
    }
    val dir = File(path)
    val volume = volumes.firstOrNull { path == it.dir.path || path.startsWith("${it.dir.path}/") } ?: volumes.first()
    val atVolumeRoot = path == volume.dir.path
    val up = { if (atVolumeRoot) onClose() else path = dir.parent ?: volume.dir.path }
    BackHandler(onBack = up)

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
            actions = { IconButton(onClose, IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Close, "关闭") } },
        ) {
            if (volumes.size in 2..4) {
                ConnectedTabs(
                    volumes.map { it to it.name },
                    { it == volume },
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                ) { path = it.dir.path }
            } else if (volumes.size > 4) {
                LazyRow(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(volumes) { SonaTab(it.name, it == volume) { path = it.dir.path } }
                }
            }
            Breadcrumbs(volume, path) { path = it }
        }

        AnimatedContent(
            targetState = listing,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            // 与导航转场同一规则：新列表全程不透明缩放盖住旧列表，不整块淡入淡出，
            // 否则两份目录文字半透明重叠成重影。
            transitionSpec = {
                ContentTransform(
                    targetContentEnter = scaleIn(tween(NAV_TRANSITION_MS), initialScale = NAV_PAGE_SCALE),
                    initialContentExit = fadeOut(tween(1, delayMillis = NAV_TRANSITION_MS)),
                    targetContentZIndex = 1f,
                )
            },
            contentKey = { it?.first },
            label = "folder",
        ) { shown ->
            // 内容不透明背景：缩放转场中盖住旧列表，不透出下层文字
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
                        coveredBy == path -> "这个文件夹已在资料库中"
                        coveredBy != null -> "已包含在“${File(coveredBy).name}”里"
                        atVolumeRoot -> "请进入存放音声的文件夹"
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
                    Icon(Icons.Rounded.Check, null)
                    Spacer(Modifier.width(8.dp))
                    Text("添加此文件夹", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

private fun summary(audio: Int, folders: Int) = when {
    audio > 0 && folders > 0 -> "本层 $audio 个音频，$folders 个子文件夹会一起扫描"
    audio > 0 -> "本层 $audio 个音频"
    folders > 0 -> "$folders 个子文件夹会一起扫描"
    else -> "文件夹还是空的，之后放入的音频会自动收录"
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
    val state = rememberLazyListState()
    LaunchedEffect(path) { state.animateScrollToItem(crumbs.lastIndex) }
    LazyRow(
        state = state,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(crumbs.size) { index ->
            val (name, target) = crumbs[index]
            val last = index == crumbs.lastIndex
            if (index > 0) {
                Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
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

@Composable
private fun FolderList(listing: Listing, added: Set<String>, onOpen: (File) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
        if (!listing.readable) {
            item { Hint("系统不允许读取这个文件夹") }
        } else if (listing.folders.isEmpty() && listing.audio.isEmpty()) {
            item { Hint("这里没有文件夹或音频") }
        }
        items(listing.folders, key = { it.dir.path }) { folder ->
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
                        Icons.Rounded.Folder,
                        null,
                        tint = if (work) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(folder.dir.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val parts = listOfNotNull(
                        folder.audio.takeIf { it > 0 }?.let { "$it 个音频" },
                        folder.folders.takeIf { it > 0 }?.let { "$it 个文件夹" },
                        "已添加".takeIf { folder.dir.path in added },
                    )
                    if (parts.isNotEmpty()) {
                        Text(
                            parts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
            }
        }
        // 音频只作预览，帮助确认是否进对了文件夹
        items(listing.audio) { name ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp, 24.dp), Alignment.Center) {
                    Icon(Icons.Rounded.Audiotrack, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline)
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

@Composable
private fun AccessRequest(playback: PlaybackViewModel, access: StorageAccess, onClose: () -> Unit, onSystemPicker: () -> Unit) {
    val updates = playback.updates
    var waiting by remember { mutableStateOf(false) }
    // 先申请 Shizuku 授权时，拿到后接着完成文件权限
    LaunchedEffect(updates.shizuku) {
        if (waiting && updates.shizuku == ShizukuState.READY) {
            waiting = false
            updates.grantPermissions()
        }
    }
    BackHandler(onBack = onClose)
    val name = if (Build.VERSION.SDK_INT >= 30) "所有文件访问权限" else "读取存储权限"
    Column(Modifier.fillMaxSize()) {
        Header("添加文件夹", onClose)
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
                Icon(Icons.Rounded.FolderOpen, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(28.dp))
            Text("需要$name", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(
                "授权后直接在应用里选择音声文件夹。\n只扫描你添加的文件夹，不会改动任何文件。",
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
                    modifier = button, shapes = ButtonDefaults.shapes()) { Text("用 Shizuku 一键授权", style = MaterialTheme.typography.titleMedium) }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(access.request, ButtonDefaults.shapes(), button) { Text("手动授权", style = MaterialTheme.typography.titleMedium) }
            } else {
                Button(access.request, ButtonDefaults.shapes(), button) { Text("去授权", style = MaterialTheme.typography.titleMedium) }
            }
            updates.grantResult?.takeIf { it != "已授权" }?.let {
                Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onSystemPicker, ButtonDefaults.shapes()) { Text("改用系统文件选择器") }
        }
    }
}
