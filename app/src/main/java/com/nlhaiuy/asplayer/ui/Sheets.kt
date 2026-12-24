package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.res.painterResource
import com.nlhaiuy.asplayer.R
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.IconButtonDefaults
import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.core.DspSettings
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.playback.PlaybackBus
import com.nlhaiuy.asplayer.playback.SleepMode
import kotlinx.coroutines.delay
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.res.stringResource

@Composable
private fun Chips(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/**
 * 播放器 … 更多菜单：只收播放器界面没有入口的功能——查看作品、
 * 倍速、音频信息与歌词偏移。更换字幕在歌词预览右方图标（横屏标题行）；播放列表（底栏右端）、定时关闭（底栏左端）、
 * 随机/循环（队列页顶栏）、声场与音量（顶栏右上）界面已有入口，不再重复。
 */
@Composable
internal fun OptionsSheet(
    playback: PlaybackViewModel,
    trackUri: String? = null,
    onOpenWork: (() -> Unit)?,
    onInfo: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    // 菜单绑定打开时的曲目，换曲自动关闭（Sona 歌词菜单同机制）
    SideEffect(playbackState.playerState.track?.uri) {
        val current = playbackState.playerState.track?.uri
        if (trackUri != null && current != null && current != trackUri) onDismiss()
    }
    Sheet(stringResource(R.string.detail_components_more_pill_1), onDismiss) {
        if (onOpenWork != null) SettingRow(stringResource(R.string.sheets_current_1), padding = 0.dp, onClick = onOpenWork)
        Choices(
            stringResource(R.string.sheets_current_2),
            listOf(0.8f, 1f, 1.25f, 1.5f),
            playbackState.playerState.speed,
            { if (it == 1f) stringResource(R.string.audio_info_on_audio_devices_removed_15) else "$it×" },
            padding = 0.dp,
        ) { playback.setSpeed(it) }
        // 音频信息两版都进菜单（正式版进度条已无格式摘要入口）
        SettingRow(stringResource(R.string.audio_info_on_audio_devices_removed_1), padding = 0.dp, onClick = onInfo)
        SettingRow(
            stringResource(R.string.sheets_current_3),
            padding = 0.dp,
            detail = stringResource(R.string.sheets_current_4, if (playbackState.lyricOffset >= 0) "+" else "", playbackState.lyricOffset / 1000f),
        ) {
            IconButton({ playback.adjustLyricOffset(-500) }, IconButtonDefaults.shapes()) {
                Icon(painterResource(R.drawable.ic_remove_rounded_fill1), stringResource(R.string.sheets_current_5))
            }
            IconButton({ playback.adjustLyricOffset(500) }, IconButtonDefaults.shapes()) {
                Icon(painterResource(R.drawable.ic_add_rounded_fill1), stringResource(R.string.sheets_current_6))
            }
        }
    }
}

/** 系统媒体音量，跟随实体音量键。 */
@Composable
private fun VolumeBar() {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    fun read() = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
    var volume by remember { mutableFloatStateOf(read()) }
    var dragging by remember { mutableStateOf(false) }
    // 系统音量变化走 ContentObserver 事件，不轮询
    DisposableEffect(context) {
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { if (!dragging) volume = read() }
        }
        context.contentResolver.registerContentObserver(
            android.provider.Settings.System.CONTENT_URI, true, observer,
        )
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_volume_down_rounded_fill1_automirrored), null)
        ValueSlider(
            volume,
            stringResource(R.string.sheets_on_change_1),
            Modifier.weight(1f).padding(horizontal = 8.dp),
            onChange = {
                dragging = true
                volume = it
                runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (it * max).roundToInt(), 0) }
            },
            onFinished = { dragging = false },
        )
        Icon(painterResource(R.drawable.ic_volume_up_rounded_fill1_automirrored), null)
    }
}

@Composable
internal fun SoundSheet(playback: PlaybackViewModel, onDismiss: () -> Unit) {
    val dsp by PlaybackBus.dsp.collectAsState()
    Sheet(stringResource(R.string.now_playing_content_2), onDismiss) {
        VolumeBar()
        SwitchRow(stringResource(R.string.sheets_dsp_1), dsp.swap, padding = 0.dp) { v -> playback.updateDsp { it.copy(swap = v) } }
        SwitchRow(stringResource(R.string.sheets_dsp_2), dsp.mono, padding = 0.dp) { v -> playback.updateDsp { it.copy(mono = v) } }
        val balance = dsp.balance
        SectionTitle(
            when {
                balance == 0f -> stringResource(R.string.sheets_balance_1)
                balance < 0 -> stringResource(R.string.sheets_balance_2, (-balance * 100).roundToInt())
                else -> stringResource(R.string.sheets_balance_3, (balance * 100).roundToInt())
            }
        )
        ValueSlider((balance + 1) / 2, stringResource(R.string.sheets_balance_4), onChange = { v ->
            val value = v * 2 - 1
            // 靠近中点时吸附居中
            playback.updateDsp { it.copy(balance = if (abs(value) < 0.06f) 0f else value) }
        })
        SectionTitle(stringResource(R.string.sheets_value_1, dsp.boostDb.roundToInt()))
        ValueSlider(dsp.boostDb / 12f, stringResource(R.string.sheets_value_2), onChange = { v ->
            playback.updateDsp { it.copy(boostDb = (v * 12).roundToInt().toFloat()) }
        })
        Text(
            stringResource(R.string.sheets_value_3),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton({ playback.updateDsp { DspSettings() } }, ButtonDefaults.shapes(), enabled = !dsp.bypass) { Text(stringResource(R.string.sheets_value_4)) }
    }
}

@Composable
internal fun SleepSheet(playback: PlaybackViewModel, onDismiss: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val sleep by PlaybackBus.sleep.collectAsState()
    Sheet(stringResource(R.string.now_playing_scheme_1), onDismiss) {
        // 秒级倒计时：睡到整秒边界再刷新（审计 44，两处共用 rememberCountdownNowMs）
        val nowMs by rememberCountdownNowMs((sleep as? SleepMode.After)?.deadlineElapsedMs)
        val current = sleep
        Text(
            when (current) {
                SleepMode.Off -> stringResource(R.string.sheets_current_7)
                SleepMode.EndOfTrack -> stringResource(R.string.sheets_current_8)
                is SleepMode.After ->
                    stringResource(R.string.sheets_current_9, TextRules.time(current.deadlineElapsedMs - nowMs))
            },
            style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.primary,
        )
        Chips {
            listOf(15, 30, 60, 90).forEach {
                SonaTab(stringResource(R.string.sheets_current_10, it), current is SleepMode.After && current.durationMs == it * 60_000L) {
                    playback.setSleepMinutes(it)
                }
            }
            SonaTab(stringResource(R.string.sheets_current_11), current == SleepMode.EndOfTrack) {
                playback.setSleep(SleepMode.EndOfTrack)
            }
        }
        // 按钮常驻：点完就移除会丢失焦点，返回键要多按一次
        TextButton({ playback.setSleep(SleepMode.Off) }, ButtonDefaults.shapes(), enabled = current != SleepMode.Off) { Text(stringResource(R.string.sheets_current_12)) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun QueueSheet(playback: PlaybackViewModel, library: LibraryViewModel, onDismiss: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val queue = playbackState.queue
    val list = rememberLazyListState(initialFirstVisibleItemIndex = playbackState.playerState.queueIndex)
    val haptics = LocalHapticFeedback.current
    // 行的稳定键：同一 uri 可在队列出现多次，用出现次序区分，拖拽中键随行走
    val queueRows = remember(queue) {
        val seen = mutableMapOf<String, Int>()
        queue.map { uri ->
            val occurrence = seen.getOrDefault(uri, 0)
            seen[uri] = occurrence + 1
            "$occurrence:$uri" to uri
        }
    }
    // 拖拽中本地排好的顺序（Sona arrangedQueue）：首次移动时建立，落位后等播放队列回应再交还
    var arrangedRows by remember { mutableStateOf<SnapshotStateList<Pair<String, String>>?>(null) }
    var draggedKey by remember { mutableStateOf<String?>(null) }
    val rows = arrangedRows ?: queueRows
    // key→原队列下标一次建表：可见行不再各自 indexOfFirst 线性扫全队列
    val queueIndexByKey = remember(queueRows) {
        queueRows.withIndex().associate { (index, row) -> row.first to index }
    }
    val reorderableState = rememberReorderableLazyListState(lazyListState = list) { from, to ->
        val arranged = arrangedRows ?: queueRows.toMutableStateList().also { arrangedRows = it }
        if (draggedKey == null) draggedKey = from.key as String
        arranged.add(to.index, arranged.removeAt(from.index))
    }
    // 落位：把拖起行在原队列的位置移到排好顺序中的位置，一次性改播放队列（Sona 同做法）；
    // 原地落下或拖拽期间队列被改动则直接交还队列显示
    SideEffect(reorderableState.isAnyItemDragging) {
        val arranged = if (reorderableState.isAnyItemDragging) null else arrangedRows
        if (arranged != null) {
            val key = draggedKey
            draggedKey = null
            val fromPosition = queueRows.indexOfFirst { it.first == key }
            val toPosition = arranged.indexOfFirst { it.first == key }
            val isSameQueue = queueRows.mapTo(HashSet()) { it.first } == arranged.mapTo(HashSet()) { it.first }
            if (isSameQueue && fromPosition >= 0 && fromPosition != toPosition) {
                playback.moveQueueItem(fromPosition, toPosition)
            } else {
                arrangedRows = null
            }
        }
    }
    // 播放队列的回应（或任何队列变化）接管显示
    SideEffect(queue) {
        if (!reorderableState.isAnyItemDragging) arrangedRows = null
    }
    // 歌曲定位。上一版半展开时定位失效的真因不在下标（queueIndex 是时间线下标，
    // 与显示顺序一致，随机也不改时间线序），在视口：表单内容列没有高度约束，
    // LazyColumn 用 weight 占满整屏高，layoutInfo 的视口是整屏；半展开时表单
    // 只露上半截，下半截在屏外。队列总高小于整屏视口时列表根本无从滚动
    // （scrollToItem 被钳到 0），当前曲在后半截就落在屏外那半里，怎么滚都露不出来；
    // 手势同理，半展开时上滑先被表单的嵌套滚动吃掉去全展开，列表要全展开后才滚。
    // 修法：队列表单内容限高半屏且跳过半展开（skipPartiallyExpanded，
    // 否则半屏之下还有半展开停靠点、打开先停更矮一档），表单高度跟内容走，
    // 视口即可见区，定位与手势滚动都按列表自身走，上滑拉不过半屏。
    // 下面等列表量好再滚、滚完校验
    // 当前曲确实进了可见区，没进再补滚一次；之后切歌时若当前曲不在可见区且
    // 没在拖拽，跟随滚过去，用户手动滚开看别处时不抢。
    val currentIndex = playbackState.playerState.queueIndex
    var located by remember { mutableStateOf(false) }
    LaunchedEffect(currentIndex, rows.size) {
        if (rows.isEmpty() || currentIndex !in rows.indices) return@LaunchedEffect
        if (reorderableState.isAnyItemDragging) return@LaunchedEffect
        if (located && list.layoutInfo.visibleItemsInfo.any { it.index == currentIndex }) {
            return@LaunchedEffect
        }
        // 等首帧布局量好（视口高度与总项数就绪），最多等约半秒
        var waited = 0
        while (waited < 30 &&
            (list.layoutInfo.viewportSize.height <= 0 || list.layoutInfo.totalItemsCount <= currentIndex)
        ) {
            delay(16)
            waited++
        }
        for (attempt in 0..1) {
            val viewport = list.layoutInfo.viewportSize.height
            list.scrollToItem(currentIndex, if (viewport > 0) -viewport / 3 else 0)
            delay(16)
            if (list.layoutInfo.visibleItemsInfo.any { it.index == currentIndex }) break
        }
        located = true
    }
    // 标题剥前缀：与目录同一套整组连续判定（00_..08_ 从 00 开始也剥）
    val stripNumbers = remember(queue) {
        groupTitlesStripNumbers(queue.map { playback.trackByUri(it)?.title.orEmpty() })
    }
    // 副行去重判定：全队同一声优/社团时副行不重复显示（时长优先，见行内）
    val uniformSubtitle = remember(queue) {
        val subs = queue.map { uri ->
            val work = library.workOf(uri)
            work?.voices?.joinToString("、")?.takeIf { it.isNotEmpty() }
                ?: work?.circle ?: playback.trackByUri(uri)?.artist?.takeIf { it.isNotBlank() }
        }
        subs.distinct().size <= 1
    }
    // 队列行按 Sona SonaListRow 规格收紧：行高 56、行距 4（横向 inset 已去掉，
    // 底色边与标题同在壳边距 16）、
    // 圆角 16、无封面、标题 15/20、副行 13/18、当前行 primaryContainer 底 + onPrimaryContainer 标题（审计 49 选中底色统一）。
    // 长按整行拖起排序（Sona longPressDraggableHandle，无常显手柄），拖起震动一下。
    Sheet(
        title = stringResource(R.string.sheets_work_1, queue.size),
        onDismiss = onDismiss,
        scrollable = false,
        // 限高半屏 + 跳过半展开：半展开时列表视口是整屏、只露上半截，
        // 定位与手势滚动都被表单展开手势挡住（见上方定位注释）；限高后
        // 打开即到半屏（短队列按实际高），列表在弹窗内自己滚。
        skipPartiallyExpanded = true,
        maxHeightFraction = 0.5f,
        headerActions = {
            val state = playbackState.playerState
            // 随机、循环放进标准按钮组（和顶栏搜索、设置同一种）：按下变宽、邻居让位，开启时整块底色
            val shuffleLabel = if (state.shuffle) stringResource(R.string.sheets_state_1) else stringResource(R.string.sheets_state_2)
            val repeatLabel = when (state.repeatMode) {
                Player.REPEAT_MODE_ONE -> stringResource(R.string.sheets_state_3)
                Player.REPEAT_MODE_ALL -> stringResource(R.string.sheets_state_4)
                else -> stringResource(R.string.sheets_state_5)
            }
            ButtonGroup(overflowIndicator = {}) {
                toggleIconItem(state.shuffle, shuffleLabel, playback::toggleShuffle) {
                    Icon(painterResource(R.drawable.ic_shuffle_rounded_fill1), null)
                }
                toggleIconItem(
                    state.repeatMode != Player.REPEAT_MODE_OFF,
                    repeatLabel,
                    playback::cycleRepeat,
                ) {
                    Icon(painterResource(if (state.repeatMode == Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one_rounded_fill1 else R.drawable.ic_repeat_rounded_fill1), null)
                }
            }
        },
    ) {
        // fill=false：队列短时列表按内容高、表单不撑满半屏；长时占满限高内剩余
        LazyColumn(Modifier.weight(1f, fill = false), state = list) {
            itemsIndexed(rows, key = { _, row -> row.first }, contentType = { _, _ -> "queue" }) { position, (key, uri) ->
                ReorderableItem(
                    state = reorderableState,
                    key = key,
                    // 行来去不淡入淡出、只邻行滑动让位（Sona 同规格）
                    animateItemModifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                ) {
                    val queueIndex = queueIndexByKey[key] ?: -1
                    val current = queueIndex == playbackState.playerState.queueIndex
                    val track = playback.trackByUri(uri)
                    val work = library.workOf(uri)
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .then(
                                if (current) {
                                    Modifier.background(MaterialTheme.colorScheme.primaryContainer)
                                } else Modifier,
                            )
                            .clickable { if (queueIndex >= 0) playback.playQueueItem(queueIndex) }
                            .longPressDraggableHandle(
                                onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                            )
                            .height(56.dp)
                            .padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 序号是行当前显示的位置（拖动排序时跟着变），不是队列里的原下标；
                        // 两位补零与目录编号列统一，当前曲换均衡器图标（同目录播放中样式）
                        Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                            if (current) {
                                Icon(
                                    painterResource(R.drawable.ic_graphic_eq_rounded_fill1), stringResource(R.string.library_is_playing_work_3),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            } else {
                                Text(
                                    trackNumberText(position + 1),
                                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                )
                            }
                        }
                        Column(Modifier.weight(1f).padding(start = 8.dp, end = 12.dp)) {
                            Text(
                                track?.title?.let { if (stripNumbers) stripLeadingTrackNumber(it) else it }
                                    ?: stringResource(R.string.sheets_work_2),
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 20.sp),
                                color = if (current) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            // 副行优先时长（队列项自带 durationMs）；没时长才显示声优/社团，
                            // 且全队相同时去重不显示，避免每行重复同一名字
                            val subtitle = track?.durationMs?.takeIf { it > 0 }?.let(TextRules::time)
                                ?: if (uniformSubtitle) "" else {
                                    work?.voices?.joinToString("、")?.takeIf { it.isNotEmpty() }
                                        ?: work?.circle ?: track?.artist?.takeIf { it.isNotBlank() }
                                        ?: work?.title ?: track?.album.orEmpty()
                                }
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        var menu by remember(key) { mutableStateOf(false) }
                        var info by remember(key) { mutableStateOf(false) }
                        Box {
                            IconButton({ menu = true }, IconButtonDefaults.shapes()) {
                                Icon(painterResource(R.drawable.ic_more_vert_rounded_fill1), stringResource(R.string.detail_components_more_pill_1))
                            }
                            AppDropdownMenu(menu, { menu = false }) {
                                AppMenuItem(
                                    stringResource(R.string.audio_info_header_1),
                                    { info = true; menu = false },
                                    icon = R.drawable.ic_info_rounded_fill0,
                                    enabled = track != null,
                                )
                                AppMenuItem(
                                    stringResource(R.string.sheets_info_1),
                                    {
                                        if (queueIndex >= 0) playback.removeQueueItem(queueIndex)
                                        menu = false
                                    },
                                    icon = R.drawable.ic_playlist_remove_rounded_fill1,
                                    enabled = !current,
                                )
                            }
                        }
                        if (info && track != null) {
                            TrackInfoSheet(library, track) { info = false }
                        }
                    }
                }
            }
        }
    }
}
