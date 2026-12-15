package com.nlhaiuy.asplayer.ui

import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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

@Composable
private fun Chips(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/**
 * 播放器 … 更多菜单：Sona 版面放不下的 asplayer 功能全部收在这里——
 * 查看作品、悬浮歌词、随机/循环（主控制行两端改快退/快进后移入，带状态）、
 * 倍速、音频信息、字幕与歌词偏移、声场。
 */
@Composable
internal fun OptionsSheet(
    playback: PlaybackViewModel,
    trackUri: String? = null,
    onQueue: () -> Unit = {},
    onSleep: () -> Unit = {},
    onOpenWork: (() -> Unit)?,
    onSound: () -> Unit,
    onInfo: () -> Unit = {},
    onSubtitle: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val floating by PlaybackBus.floating.collectAsStateWithLifecycle()
    val setFloating = rememberFloatingToggle(playback)
    // 菜单绑定打开时的曲目，换曲自动关闭（Sona 歌词菜单同机制）
    LaunchedEffect(playbackState.playerState.track?.uri) {
        val current = playbackState.playerState.track?.uri
        if (trackUri != null && current != null && current != trackUri) onDismiss()
    }
    Sheet("更多", onDismiss, skipPartiallyExpanded = false) {
        // 歌词页盖住底栏，队列/定时入口补进菜单（Sona 歌词菜单同两行）
        SettingRow("播放列表", padding = 0.dp, onClick = onQueue)
        SettingRow("定时关闭", padding = 0.dp, onClick = onSleep)
        if (onOpenWork != null) SettingRow("查看作品", padding = 0.dp, onClick = onOpenWork)
        // 两版一致：标题行只留更多，悬浮歌词开关收进这里
        SwitchRow("悬浮歌词", floating.enabled, padding = 0.dp) { setFloating(it) }
        // 随机/循环从主控制行移入：开关显示当前状态，已开随机也能在这里关
        val playerState = playbackState.playerState
        SwitchRow("随机播放", playerState.shuffle, padding = 0.dp) { playback.toggleShuffle() }
        SettingRow(
            "循环模式",
            padding = 0.dp,
            detail = when (playerState.repeatMode) {
                Player.REPEAT_MODE_ONE -> "单曲循环"
                Player.REPEAT_MODE_ALL -> "列表循环"
                else -> "不循环"
            },
            onClick = { playback.cycleRepeat() },
        ) {
            Icon(
                if (playerState.repeatMode == Player.REPEAT_MODE_ONE) {
                    Icons.Rounded.RepeatOne
                } else Icons.Rounded.Repeat,
                null,
                tint = if (playerState.repeatMode != Player.REPEAT_MODE_OFF) {
                    MaterialTheme.colorScheme.primary
                } else MaterialTheme.colorScheme.outline,
            )
        }
        Choices(
            "播放速度",
            listOf(0.8f, 1f, 1.25f, 1.5f),
            playbackState.playerState.speed,
            { if (it == 1f) "原速" else "$it×" },
            padding = 0.dp,
        ) { playback.setSpeed(it) }
        // 音频信息两版都进菜单（正式版进度条已无格式摘要入口）
        SettingRow("音频信息", padding = 0.dp, onClick = onInfo)
        SettingRow("更换字幕", padding = 0.dp, onClick = onSubtitle)
        SettingRow(
            "歌词偏移",
            padding = 0.dp,
            detail = "${if (playbackState.lyricOffset >= 0) "+" else ""}${playbackState.lyricOffset / 1000f} 秒",
        ) {
            IconButton({ playback.adjustLyricOffset(-500) }, IconButtonDefaults.shapes()) {
                Icon(Icons.Rounded.Remove, "歌词延后 0.5 秒")
            }
            IconButton({ playback.adjustLyricOffset(500) }, IconButtonDefaults.shapes()) {
                Icon(Icons.Rounded.Add, "歌词提前 0.5 秒")
            }
        }
        // 图标与顶栏右上一致：Sona 的 Equalizer
        SettingRow("声场与音量", padding = 0.dp, onClick = onSound) {
            Icon(Icons.Rounded.Equalizer, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            if (!dragging) volume = read()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Rounded.VolumeDown, null)
        ValueSlider(
            volume,
            "音量",
            Modifier.weight(1f).padding(horizontal = 8.dp),
            onChange = {
                dragging = true
                volume = it
                runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (it * max).roundToInt(), 0) }
            },
            onFinished = { dragging = false },
        )
        Icon(Icons.AutoMirrored.Rounded.VolumeUp, null)
    }
}

@Composable
internal fun SoundSheet(playback: PlaybackViewModel, onDismiss: () -> Unit) {
    val dsp by PlaybackBus.dsp.collectAsStateWithLifecycle()
    Sheet("声场与音量", onDismiss) {
        VolumeBar()
        SwitchRow("左右声道互换", dsp.swap, padding = 0.dp) { v -> playback.updateDsp { it.copy(swap = v) } }
        SwitchRow("单声道混合（单耳收听）", dsp.mono, padding = 0.dp) { v -> playback.updateDsp { it.copy(mono = v) } }
        val balance = dsp.balance
        SectionTitle(
            when {
                balance == 0f -> "左右平衡：居中"
                balance < 0 -> "左右平衡：偏左 ${(-balance * 100).roundToInt()}%"
                else -> "左右平衡：偏右 ${(balance * 100).roundToInt()}%"
            }
        )
        ValueSlider((balance + 1) / 2, "左右平衡", onChange = { v ->
            val value = v * 2 - 1
            // 靠近中点时吸附居中
            playback.updateDsp { it.copy(balance = if (abs(value) < 0.06f) 0f else value) }
        })
        SectionTitle("音量增强 +${dsp.boostDb.roundToInt()} dB")
        ValueSlider(dsp.boostDb / 12f, "音量增强", onChange = { v ->
            playback.updateDsp { it.copy(boostDb = (v * 12).roundToInt().toFloat()) }
        })
        Text(
            "用于音量过小的耳语作品，峰值会自动限幅。全部归零时音频原样输出。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton({ playback.updateDsp { DspSettings() } }, ButtonDefaults.shapes(), enabled = !dsp.bypass) { Text("全部复位") }
    }
}

@Composable
internal fun SleepSheet(playback: PlaybackViewModel, onDismiss: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val sleep by PlaybackBus.sleep.collectAsStateWithLifecycle()
    Sheet("定时关闭", onDismiss) {
        // 读取播放进度使剩余时间随界面刷新
        playbackState.playerState.positionMs
        val current = sleep
        Text(
            when (current) {
                SleepMode.Off -> "结束前 30 秒淡出"
                SleepMode.EndOfTrack -> "播完当前曲目后停止"
                is SleepMode.After ->
                    "剩余 ${TextRules.time(current.deadlineElapsedMs - SystemClock.elapsedRealtime())}"
            },
            style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.primary,
        )
        Chips {
            listOf(15, 30, 60, 90).forEach {
                SonaTab("$it 分钟", current is SleepMode.After && current.durationMs == it * 60_000L) {
                    playback.setSleepMinutes(it)
                }
            }
            SonaTab("播完当前", current == SleepMode.EndOfTrack) {
                playback.setSleep(SleepMode.EndOfTrack)
            }
        }
        // 按钮常驻：点完就移除会丢失焦点，返回键要多按一次
        TextButton({ playback.setSleep(SleepMode.Off) }, ButtonDefaults.shapes(), enabled = current != SleepMode.Off) { Text("取消定时") }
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
    val reorderableState = rememberReorderableLazyListState(lazyListState = list) { from, to ->
        val arranged = arrangedRows ?: queueRows.toMutableStateList().also { arrangedRows = it }
        if (draggedKey == null) draggedKey = from.key as String
        arranged.add(to.index, arranged.removeAt(from.index))
    }
    // 落位：把拖起行在原队列的位置移到排好顺序中的位置，一次性改播放队列（Sona 同做法）；
    // 原地落下或拖拽期间队列被改动则直接交还队列显示
    LaunchedEffect(reorderableState.isAnyItemDragging) {
        if (reorderableState.isAnyItemDragging) return@LaunchedEffect
        val arranged = arrangedRows ?: return@LaunchedEffect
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
    // 播放队列的回应（或任何队列变化）接管显示
    LaunchedEffect(queue) {
        if (!reorderableState.isAnyItemDragging) arrangedRows = null
    }
    // 队列行按 Sona SonaListRow/QueueItemHeight 规格：行高 64、横向 inset 8、行距 4、
    // 圆角 16、封面 48、标题 15/20、副行 13/18、当前行 surfaceContainer 底 + primary 标题。
    // 长按整行拖起排序（Sona longPressDraggableHandle，无常显手柄），拖起震动一下。
    Sheet(
        title = "播放队列 ${queue.size}",
        onDismiss = onDismiss,
        scrollable = false,
        headerActions = {
            val state = playbackState.playerState
            IconButton(playback::toggleShuffle, IconButtonDefaults.shapes()) {
                Icon(
                    Icons.Rounded.Shuffle,
                    if (state.shuffle) "关闭随机播放" else "随机播放",
                    tint = if (state.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                )
            }
            IconButton(playback::cycleRepeat, IconButtonDefaults.shapes()) {
                Icon(
                    if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    when (state.repeatMode) {
                        Player.REPEAT_MODE_ONE -> "单曲循环"
                        Player.REPEAT_MODE_ALL -> "列表循环"
                        else -> "循环关闭"
                    },
                    tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline,
                )
            }
        },
    ) {
        LazyColumn(Modifier.weight(1f), state = list) {
            items(rows, key = { it.first }) { (key, uri) ->
                ReorderableItem(
                    state = reorderableState,
                    key = key,
                    // 行来去不淡入淡出、只邻行滑动让位（Sona 同规格）
                    animateItemModifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                ) {
                    val queueIndex = queueRows.indexOfFirst { it.first == key }
                    val current = queueIndex == playbackState.playerState.queueIndex
                    val track = playback.trackByUri(uri)
                    val work = library.workOf(uri)
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .then(
                                if (current) {
                                    Modifier.background(MaterialTheme.colorScheme.surfaceContainer)
                                } else Modifier,
                            )
                            .clickable { if (queueIndex >= 0) playback.playQueueItem(queueIndex) }
                            .longPressDraggableHandle(
                                onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                            )
                            .height(64.dp)
                            .padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(library.coverOf(uri), Modifier.size(48.dp), corner = 12.dp)
                        Column(Modifier.weight(1f).padding(start = 16.dp, end = 12.dp)) {
                            Text(
                                track?.title ?: "未知曲目",
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 20.sp),
                                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                work?.voices?.joinToString("、")?.takeIf { it.isNotEmpty() }
                                    ?: work?.circle ?: track?.artist?.takeIf { it.isNotBlank() }
                                    ?: work?.title ?: track?.album.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            { if (queueIndex >= 0) playback.removeQueueItem(queueIndex) },
                            IconButtonDefaults.shapes(),
                            enabled = !current,
                        ) {
                            Icon(Icons.Rounded.Close, "移出队列")
                        }
                    }
                }
            }
        }
    }
}
