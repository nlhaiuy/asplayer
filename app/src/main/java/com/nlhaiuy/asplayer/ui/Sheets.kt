package com.nlhaiuy.asplayer.ui

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.core.DspSettings
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.playback.PlaybackBus
import com.nlhaiuy.asplayer.playback.SleepMode
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
private fun Chips(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
internal fun OptionsSheet(
    model: PlayerViewModel,
    onInfo: () -> Unit,
    onOpenWork: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val state = model.state
    val loop by PlaybackBus.abLoop.collectAsStateWithLifecycle()
    val floating by PlaybackBus.floating.collectAsStateWithLifecycle()
    val setFloating = rememberFloatingToggle(model)
    val pickSubtitle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.loadManualSubtitle(it)
    }
    Sheet("更多", onDismiss) {
        SettingRow("音频信息", padding = 0.dp, onClick = onInfo)
        if (onOpenWork != null) SettingRow("查看作品", padding = 0.dp, onClick = onOpenWork)
        SwitchRow("悬浮歌词", floating.enabled, padding = 0.dp) { setFloating(it) }
        SectionTitle("播放速度")
        Chips {
            listOf(0.5f, 0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 2f).forEach {
                FilterChip(state.speed == it, { model.setSpeed(it) }, { Text("$it×") })
            }
        }
        SectionTitle("片段循环")
        Chips {
            FilterChip(
                loop.startMs != null,
                model::cycleAbLoop,
                {
                    Text(
                        when {
                            loop.startMs == null -> "设置 A 点"
                            loop.endMs == null -> "设置 B 点"
                            else -> "清除 A-B 循环"
                        }
                    )
                },
            )
        }
        SectionTitle("歌词时间 ${if (model.lyricOffset >= 0) "+" else ""}${model.lyricOffset / 1000f} 秒")
        Chips {
            TextButton({ model.adjustLyricOffset(-500) }) { Text("延后 0.5 秒") }
            TextButton({ model.adjustLyricOffset(500) }) { Text("提前 0.5 秒") }
            TextButton({ pickSubtitle.launch(arrayOf("*/*")) }) { Text("换字幕") }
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
internal fun SoundSheet(model: PlayerViewModel, onDismiss: () -> Unit) {
    val dsp by PlaybackBus.dsp.collectAsStateWithLifecycle()
    Sheet("声场与音量", onDismiss) {
        VolumeBar()
        SwitchRow("左右声道互换", dsp.swap, padding = 0.dp) { v -> model.updateDsp { it.copy(swap = v) } }
        SwitchRow("单声道混合（单耳收听）", dsp.mono, padding = 0.dp) { v -> model.updateDsp { it.copy(mono = v) } }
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
            model.updateDsp { it.copy(balance = if (abs(value) < 0.06f) 0f else value) }
        })
        SectionTitle("音量增强 +${dsp.boostDb.roundToInt()} dB")
        ValueSlider(dsp.boostDb / 12f, "音量增强", onChange = { v ->
            model.updateDsp { it.copy(boostDb = (v * 12).roundToInt().toFloat()) }
        })
        Text(
            "用于音量过小的耳语作品，峰值会自动限幅。全部归零时音频原样输出。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton({ model.updateDsp { DspSettings() } }, enabled = !dsp.bypass) { Text("全部复位") }
    }
}

@Composable
internal fun SleepSheet(model: PlayerViewModel, onDismiss: () -> Unit) {
    val sleep by PlaybackBus.sleep.collectAsStateWithLifecycle()
    var custom by remember { mutableFloatStateOf(0.25f) }
    val minutes = (custom * 175).roundToInt() + 5
    val settings = model.settings
    Sheet("定时关闭", onDismiss) {
        val current = sleep
        // 读取播放进度使剩余时间随界面刷新
        model.state.positionMs
        Text(
            when (current) {
                SleepMode.Off -> "未开启"
                SleepMode.EndOfTrack -> "播完当前曲目后停止"
                is SleepMode.After ->
                    "剩余 ${TextRules.time(current.deadlineElapsedMs - SystemClock.elapsedRealtime())}"
            },
            color = MaterialTheme.colorScheme.primary,
        )
        Chips {
            listOf(15, 30, 45, 60, 90, 120).forEach {
                FilterChip(false, { model.setSleepMinutes(it) }, { Text("$it 分钟") })
            }
            FilterChip(
                current == SleepMode.EndOfTrack,
                { model.setSleep(SleepMode.EndOfTrack) },
                { Text("播完当前") },
            )
        }
        ValueSlider(custom, "自定义分钟数", onChange = { custom = it })
        Row {
            TextButton({ model.setSleepMinutes(minutes) }) { Text("开始 $minutes 分钟") }
            if (current != SleepMode.Off) TextButton({ model.setSleep(SleepMode.Off) }) { Text("取消定时") }
        }
        Choices(
            "结束前淡出",
            listOf(0, 10, 30, 60, 120),
            settings.fadeSeconds,
            { if (it == 0) "关" else "$it 秒" },
            padding = 0.dp,
        ) { v -> model.updateSettings { it.copy(fadeSeconds = v) } }
        SwitchRow("停止后退回淡出起点", settings.sleepRewind, padding = 0.dp) { v -> model.updateSettings { it.copy(sleepRewind = v) } }
        SwitchRow("快结束时摇一摇重新计时", settings.shakeExtend, padding = 0.dp) { v -> model.updateSettings { it.copy(shakeExtend = v) } }
    }
}

@Composable
internal fun QueueSheet(model: PlayerViewModel, onDismiss: () -> Unit) {
    val queue = model.queue
    val list = rememberLazyListState(initialFirstVisibleItemIndex = model.state.queueIndex)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        val state = model.state
        Row(Modifier.padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("播放队列 ${queue.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(model::toggleShuffle) {
                Icon(
                    Icons.Rounded.Shuffle,
                    if (state.shuffle) "关闭随机播放" else "随机播放",
                    tint = if (state.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                )
            }
            IconButton(model::cycleRepeat) {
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
        }
        LazyColumn(Modifier.navigationBarsPadding(), state = list) {
            itemsIndexed(queue) { index, uri ->
                val current = index == model.state.queueIndex
                Row(
                    Modifier.fillMaxWidth().clickable { model.playQueueItem(index) }
                        .padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        model.trackByUri(uri)?.title ?: "未知曲目",
                        Modifier.weight(1f).padding(vertical = 12.dp),
                        color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton({ model.removeQueueItem(index) }, enabled = !current) {
                        Icon(Icons.Rounded.Close, "移出队列")
                    }
                }
            }
        }
    }
}

