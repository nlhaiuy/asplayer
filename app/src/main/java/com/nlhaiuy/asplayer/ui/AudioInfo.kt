package com.nlhaiuy.asplayer.ui

import androidx.compose.runtime.produceState
import com.nlhaiuy.asplayer.core.AudioHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.core.Files
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.playback.PlaybackBus

/** 播放页上的一行格式摘要，如 “FLAC · 24 bit · 96 kHz”。 */
internal fun formatBadge(playback: PlaybackViewModel, track: Track): String {
    val header = playback.uiState.value.header
    return listOfNotNull(
        header?.container ?: Files.ext(track.fileName).uppercase(),
        header?.bitsPerSample?.takeIf { it > 0 }?.let { "$it bit" },
        header?.sampleRate?.takeIf { it > 0 }?.let(TextRules::kHz),
        bitrate(track),
    ).joinToString(" · ")
}

private fun bitrate(track: Track): String? =
    if (track.durationMs > 0 && track.size > 0) "${track.size * 8 / track.durationMs} kbps" else null

private fun channels(count: Int) = when (count) {
    1 -> "单声道"
    2 -> "立体声"
    else -> "$count 声道"
}

private fun encodingName(encoding: Int): String? = when (encoding) {
    C.ENCODING_PCM_16BIT -> "PCM 16 bit"
    C.ENCODING_PCM_24BIT -> "PCM 24 bit"
    C.ENCODING_PCM_32BIT -> "PCM 32 bit"
    C.ENCODING_PCM_FLOAT -> "PCM 32 bit 浮点"
    0 -> null
    else -> "编码 $encoding"
}

private fun deviceType(type: Int) = when (type) {
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "内置扬声器"
    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "有线耳机"
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "蓝牙"
    AudioDeviceInfo.TYPE_BLE_HEADSET -> "蓝牙 LE"
    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB 音频"
    AudioDeviceInfo.TYPE_HDMI -> "HDMI"
    else -> "其他设备"
}

private fun outputDevice(manager: AudioManager): AudioDeviceInfo? {
    if (Build.VERSION.SDK_INT >= 33) {
        val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
        return manager.getAudioDevicesForAttributes(media).firstOrNull()
    }
    // 旧系统查不到实际路由，按系统常见优先级推断
    val order = listOf(
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
    )
    val devices = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
    return order.firstNotNullOfOrNull { type -> devices.firstOrNull { it.type == type } }
}

@Composable
private fun InfoRow(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
        Text(label, Modifier.width(92.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f))
    }
}

@Composable
internal fun AudioInfoSheet(playback: PlaybackViewModel, library: LibraryViewModel, onDismiss: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val track = playbackState.playerState.track ?: return
    val path by PlaybackBus.audio.collectAsStateWithLifecycle()
    val dsp by PlaybackBus.dsp.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val header = playbackState.header
    val device = outputDevice(manager)
    // 耳机插拔事件驱动面板更新（不靠播放进度轮询）
    var deviceTick by remember { mutableIntStateOf(0) }
    DisposableEffect(manager) {
        val callback = object : android.media.AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) { deviceTick++ }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) { deviceTick++ }
        }
        manager.registerAudioDeviceCallback(callback, null)
        onDispose { manager.unregisterAudioDeviceCallback(callback) }
    }
    deviceTick

    Sheet("音频信息", onDismiss) {
        SelectionContainer {
            Column {
                FileSection(track, header, path.sampleRate, path.channels)
                TagSection(library, track)
                Section("解码与输出") {
                    InfoRow("编码格式", path.codecs ?: path.mimeType)
                    InfoRow("解码器", if (path.mimeType == "audio/raw") "无需解码（PCM）" else path.decoder)
                    InfoRow("输出格式", encodingName(path.outputEncoding))
                    InfoRow("输出采样率", path.outputSampleRate.takeIf { it > 0 }?.let(TextRules::kHz))
                    InfoRow("缓冲区", path.bufferBytes.takeIf { it > 0 }?.let { TextRules.size(it.toLong()) })
                    InfoRow("高解析度", if (libraryState.settings.hiRes) "已开启" else "已关闭（16 bit 输出）")
                    InfoRow("声场处理", if (dsp.bypass) "无（原样送出）" else "已启用")
                    InfoRow("倍速", if (playbackState.playerState.speed == 1f) "原速" else "${playbackState.playerState.speed}×")
                }
                Section("播放设备") {
                    InfoRow("类型", device?.let { deviceType(it.type) })
                    InfoRow("名称", device?.productName?.toString())
                    InfoRow("支持采样率", device?.sampleRates?.takeIf { it.isNotEmpty() }
                        ?.joinToString("、") { TextRules.kHz(it) })
                    InfoRow(
                        "系统主输出",
                        manager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()?.let(TextRules::kHz),
                    )
                }
                Text(
                    "“输出格式”是应用交给系统的数据。系统混音器、蓝牙编码仍可能重采样或压缩。",
                    Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FileSection(track: Track, header: AudioHeader?, sampleRate: Int = 0, channelCount: Int = 0) {
    Section("源文件") {
        InfoRow("文件名", track.fileName)
        InfoRow("位置", track.folderPath)
        InfoRow("大小", track.size.takeIf { it > 0 }?.let(TextRules::size))
        InfoRow("时长", track.durationMs.takeIf { it > 0 }?.let(TextRules::time))
        InfoRow("容器", header?.container ?: Files.ext(track.fileName).uppercase())
        InfoRow("采样率", (header?.sampleRate ?: sampleRate).takeIf { it > 0 }?.let(TextRules::kHz))
        InfoRow(
            "位深",
            header?.bitsPerSample?.takeIf { it > 0 }?.let { "$it bit${if (header?.isFloat == true) " 浮点" else ""}" },
        )
        InfoRow("声道", (header?.channels ?: channelCount).takeIf { it > 0 }?.let(::channels))
        InfoRow("平均码率", bitrate(track))
        InfoRow("字幕", track.subtitleName)
    }
}

@Composable
private fun TagSection(library: LibraryViewModel?, track: Track, code: String? = null) {
    Section("歌曲标签") {
        InfoRow("标题", track.title)
        InfoRow("艺术家", track.artist)
        InfoRow("专辑", track.album)
        InfoRow("专辑艺术家", track.albumArtist)
        InfoRow("曲目号", track.trackNo.takeIf { it > 0 }?.toString())
        InfoRow("碟号", track.discNo.takeIf { it > 0 }?.toString())
        InfoRow("年份", track.year)
        InfoRow("流派", track.genre)
        InfoRow("作曲", track.composer)
        InfoRow("RJ 号", code ?: library?.workOf(track.uri)?.code)
    }
}

/** 任意曲目的标签与文件信息，无需先播放。 */
@Composable
internal fun TrackInfoSheet(library: LibraryViewModel, track: Track, onDismiss: () -> Unit) {
    val header by produceState<AudioHeader?>(null, track.uri) {
        value = library.header(track.uri)
    }
    Sheet("歌曲信息", onDismiss) {
        SelectionContainer {
            Column {
                TagSection(library, track)
                FileSection(track, header)
            }
        }
    }
}

/** 在线/站点曲目的歌曲信息：没有本地文件头，只显示曲目自带标签与文件字段。 */
@Composable
internal fun TrackInfoSheet(track: Track, code: String?, onDismiss: () -> Unit) {
    Sheet("歌曲信息", onDismiss) {
        SelectionContainer {
            Column {
                TagSection(null, track, code)
                FileSection(track, null)
            }
        }
    }
}
