package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.core.OnlineWork
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.WorkCode
import com.nlhaiuy.asplayer.data.OnlineClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val ORDERS = listOf("release" to "最新", "dl_count" to "热门", "rate_average_2dp" to "评分")

@Composable
internal fun OnlineHost(model: PlayerViewModel) {
    val work = model.onlineWork
    if (work != null) OnlineWorkScreen(model, work) else OnlineScreen(model)
}

private fun count(value: Long) = if (value >= 10_000) "%.1f万".format(value / 10_000.0) else value.toString()

@Composable
private fun OnlineScreen(model: PlayerViewModel) {
    var searching by rememberSaveable { mutableStateOf(model.onlineQuery.isNotEmpty()) }
    var text by rememberSaveable { mutableStateOf(model.onlineQuery) }
    var account by remember { mutableStateOf(false) }
    val works = model.onlineWorks

    LaunchedEffect(Unit) { if (works.isEmpty() && !model.onlineLoading && model.onlineError == null) model.onlineReload() }
    // 输入停顿后再搜，避免每个字都请求
    LaunchedEffect(text) {
        if (text != model.onlineQuery) {
            delay(450)
            model.onlineFilter(query = text)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Header(
            "asmr.one",
            onTitleClick = { model.switchOnline(false) },
            actions = {
                if (model.onlineLoading && works.isNotEmpty()) LoadingIndicator(Modifier.size(32.dp))
                IconButton({
                    if (searching) text = ""
                    searching = !searching
                }) {
                    Icon(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, if (searching) "关闭搜索" else "搜索")
                }
                IconButton({ account = true }) {
                    Icon(
                        Icons.Rounded.AccountCircle,
                        if (model.account == null) "登录" else "账号",
                        tint = if (model.account == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                    )
                }
            },
        ) {
            if (searching) {
                SearchField(text, focus = text.isEmpty(), hint = "标题、RJ 号、社团、声优、标签") { text = it }
            }
            LazyRow(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(ORDERS) { (order, label) -> PillTab(label, model.onlineOrder == order) { model.onlineFilter(order = order) } }
                item { PillTab("仅字幕", model.onlineSubtitleOnly) { model.onlineFilter(subtitleOnly = !model.onlineSubtitleOnly) } }
            }
        }

        when {
            works.isEmpty() && model.onlineError != null -> Column(
                Modifier.fillMaxWidth().padding(top = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Hint(model.onlineError.orEmpty())
                Button(model::onlineReload) { Text("重试") }
            }
            works.isEmpty() && model.onlineLoading -> Box(Modifier.fillMaxSize(), Alignment.Center) { LoadingIndicator() }
            works.isEmpty() -> Hint("没有找到作品")
            else -> WorkGrid(model)
        }
    }
    if (account) AccountSheet(model) { account = false }
}

@Composable
private fun WorkGrid(model: PlayerViewModel) {
    val state = rememberLazyGridState()
    val works = model.onlineWorks
    val nearEnd by remember { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= works.size - 6 } }
    LaunchedEffect(nearEnd, works.size) { if (nearEnd) model.onlineMore() }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(156.dp),
        state = state,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = LocalBottomInset.current + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(works, key = { it.id }) { work ->
            Column(Modifier.clickable { model.openOnlineWork(work) }) {
                Box {
                    Cover(OnlineClient.cover(work.id), Modifier.fillMaxWidth().aspectRatio(4f / 3f), corner = 20.dp)
                    if (work.hasSubtitle) {
                        Surface(
                            Modifier.padding(8.dp),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                        ) {
                            Text(
                                "字幕",
                                Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                    }
                }
                Text(
                    work.title,
                    Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(work.code, work.circle).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(
                        work.rating.takeIf { it > 0 }?.let { "★ %.2f".format(it) },
                        work.downloads.takeIf { it > 0 }?.let { "${count(it)} 下载" },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) {
                when {
                    model.onlineError != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(model.onlineError.orEmpty(), color = MaterialTheme.colorScheme.error)
                        TextButton(model::onlineMore) { Text("重试") }
                    }
                    model.onlineLoading -> LoadingIndicator(Modifier.size(40.dp))
                    works.size >= model.onlineTotal -> Text(
                        "共 ${model.onlineTotal} 部",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun OnlineWorkScreen(model: PlayerViewModel, work: OnlineWork) {
    val uriHandler = LocalUriHandler.current
    var menu by remember { mutableStateOf(false) }
    val collapsed = remember(work.id) { mutableStateMapOf<String, Boolean>() }
    val groups = model.onlineGroups
    val current = model.state.track?.uri

    Page(
        work.code,
        onBack = model::closeOnlineWork,
        actions = {
            Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "作品选项") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        { Text("打开 DLsite 页面") },
                        { menu = false; runCatching { uriHandler.openUri(WorkCode.pageUrl(work.code)) } },
                    )
                }
            }
        },
    ) {
        item {
            Cover(
                OnlineClient.cover(work.id),
                Modifier.fillMaxWidth().padding(top = 8.dp).aspectRatio(4f / 3f),
                corner = 28.dp,
                scale = ContentScale.Fit,
            )
        }
        item {
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(work.title, style = MaterialTheme.typography.titleLarge)
                Text(
                    listOfNotNull(
                        work.release,
                        work.rating.takeIf { it > 0 }?.let { "★ %.2f（%d）".format(it, work.ratingCount) },
                        work.downloads.takeIf { it > 0 }?.let { "${count(it)} 下载" },
                        work.durationSec.takeIf { it > 0 }?.let { TextRules.time(it * 1000) },
                    ).joinToString(" · "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    { groups?.firstOrNull()?.let { model.playOnline(it, 0) } },
                    Modifier.fillMaxWidth().height(52.dp),
                    enabled = !groups.isNullOrEmpty(),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Text("播放")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    work.circle?.let { Pill("社团 $it") { model.onlineSearch("\$circle:$it\$") } }
                    work.voices.forEach { Pill("CV $it") { model.onlineSearch("\$va:$it\$") } }
                    // 同一作品的其他语言版本
                    work.editions.forEach { (label, id) -> Pill(label) { model.openOnlineById(id) } }
                }
                if (work.tags.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(work.tags) { tag -> Pill("#$tag") { model.onlineSearch("\$tag:$tag\$") } }
                    }
                }
            }
        }
        when {
            model.onlineWorkError != null -> item {
                Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Hint(model.onlineWorkError.orEmpty())
                    Button({ model.openOnlineWork(work) }) { Text("重试") }
                }
            }
            groups == null -> item {
                Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { LoadingIndicator() }
            }
            groups.isEmpty() -> item { Hint("这部作品没有可播放的音频") }
            else -> groups.forEach { group ->
                val closed = collapsed[group.path] == true
                item(key = "h:${group.path}") {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(16.dp))
                            .clickable { collapsed[group.path] = !closed }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            group.path.ifEmpty { "音频" } + " · ${group.tracks.size}",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(if (closed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess, null)
                    }
                }
                if (!closed) {
                    items(group.tracks.size, key = { "t:${group.tracks[it].uri}" }) { index ->
                        val track = group.tracks[index]
                        val playing = track.uri == current
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .background(if (playing) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable { model.playOnline(group, index) }
                                .heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (playing) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                                null,
                                tint = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(
                                    track.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val line = listOfNotNull(
                                    track.durationMs.takeIf { it > 0 }?.let(TextRules::time),
                                    "%.1f MB".format(track.size / 1_048_576.0).takeIf { track.size > 0 },
                                ).joinToString(" · ")
                                if (line.isNotEmpty()) {
                                    Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (track.subtitleUri != null) {
                                Icon(Icons.Rounded.Subtitles, "有字幕", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountSheet(model: PlayerViewModel, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var host by remember { mutableStateOf(model.onlineHost) }

    Sheet(if (model.account == null) "登录 asmr.one" else "账号", onDismiss) {
        val user = model.account
        if (user != null) {
            Text("已登录为 $user", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 8.dp))
            OutlinedButton({ model.logout() }, Modifier.fillMaxWidth().height(52.dp)) { Text("退出登录") }
        } else {
            Text(
                "登录后可使用账号功能；不登录也能浏览和收听。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth(), label = { Text("用户名") }, singleLine = true,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                password, { password = it }, Modifier.fillMaxWidth(), label = { Text("密码") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            error?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(
                {
                    busy = true
                    error = null
                    scope.launch {
                        error = model.login(name, password)
                        busy = false
                    }
                },
                Modifier.fillMaxWidth().padding(top = 16.dp).height(52.dp),
                enabled = !busy && name.isNotBlank() && password.isNotEmpty(),
            ) { Text(if (busy) "登录中…" else "登录") }
        }
        Text(
            "接口地址",
            Modifier.padding(top = 24.dp, bottom = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        OutlinedTextField(
            host, { host = it }, Modifier.fillMaxWidth(), singleLine = true,
            supportingText = { Text("默认自动选用可用的镜像；无法连接时可手动填写") },
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
            TextButton({ model.setOnlineHost(""); host = model.onlineHost }) { Text("恢复默认") }
            TextButton({ model.setOnlineHost(host) }) { Text("应用") }
        }
    }
}
