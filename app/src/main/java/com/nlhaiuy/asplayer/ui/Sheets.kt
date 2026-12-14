package com.nlhaiuy.asplayer.ui

import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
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
import androidx.compose.material.icons.rounded.Add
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.core.DspSettings
import com.nlhaiuy.asplayer.core.SKIP_BACK
import com.nlhaiuy.asplayer.core.SKIP_FORWARD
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

/**
 * 播放器 … 更多菜单：Sona 版面放不下的 asplayer 功能全部收在这里——
 * 查看作品、后退/前进秒数、A-B 循环、倍速、音频信息、字幕与歌词偏移、声场。
 */
@Composable
internal fun OptionsSheet(
    playback: PlaybackViewModel,
    onOpenWork: (() -> Unit)?,
    onSound: () -> Unit,
    onInfo: () -> Unit = {},
    onSubtitle: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val loop by PlaybackBus.abLoop.collectAsStateWithLifecycle()
    val floating by PlaybackBus.floating.collectAsStateWithLifecycle()
    val setFloating = rememberFloatingToggle(playback)
    Sheet("更多", onDismiss) {
        if (onOpenWork != null) SettingRow("查看作品", padding = 0.dp, onClick = onOpenWork)
        // 正式版标题行只留更多，悬浮歌词开关收进这里；测试版标题行有开关钮，不重复
        if (!com.nlhaiuy.asplayer.BuildConfig.IS_BETA) {
            SwitchRow("悬浮歌词", floating.enabled, padding = 0.dp) { setFloating(it) }
        }
        if (com.nlhaiuy.asplayer.BuildConfig.IS_BETA) {
        SettingRow("后退 $SKIP_BACK 秒", padding = 0.dp) { playback.skip(-SKIP_BACK) }
        SettingRow("前进 $SKIP_FORWARD 秒", padding = 0.dp) { playback.skip(SKIP_FORWARD) }
        SettingRow(
            "A-B 循环",
            padding = 0.dp,
            detail = when {
                loop.startMs == null -> "点按设置起点"
                loop.endMs == null -> "已设起点，点按设置终点"
                else -> "循环中，点按清除"
            },
        ) { playback.cycleAbLoop() }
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
        if (com.nlhaiuy.asplayer.BuildConfig.IS_BETA) {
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
        }
        SettingRow("声场与音量", padding = 0.dp, onClick = onSound)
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

@Composable
internal fun QueueSheet(playback: PlaybackViewModel, onDismiss: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val queue = playbackState.queue
    val list = rememberLazyListState(initialFirstVisibleItemIndex = playbackState.playerState.queueIndex)
    // 与其他底部弹窗共用 Sheet 壳（形状/底色/内边距/标题/关闭统一），列表自己滚动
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
            itemsIndexed(queue) { index, uri ->
                val current = index == playbackState.playerState.queueIndex
                Row(
                    Modifier.fillMaxWidth().clickable { playback.playQueueItem(index) }
                        .padding(end = 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        playback.trackByUri(uri)?.title ?: "未知曲目",
                        Modifier.weight(1f).padding(vertical = 12.dp),
                        color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton({ playback.removeQueueItem(index) }, IconButtonDefaults.shapes(), enabled = !current) {
                        Icon(Icons.Rounded.Close, "移出队列")
                    }
                }
            }
        }
    }
}
