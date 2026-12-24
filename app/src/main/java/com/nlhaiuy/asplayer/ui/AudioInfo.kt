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
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.core.Files
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.playback.PlaybackBus
import com.nlhaiuy.asplayer.R
import androidx.compose.ui.res.stringResource

private fun bitrate(track: Track): String? =
    if (track.durationMs > 0 && track.size > 0) "${track.size * 8 / track.durationMs} kbps" else null

@Composable
private fun channels(count: Int) = when (count) {
    1 -> stringResource(R.string.audio_info_channels_1)
    2 -> stringResource(R.string.audio_info_channels_2)
    else -> stringResource(R.string.audio_info_channels_3, count)
}

@Composable
private fun encodingName(encoding: Int): String? = when (encoding) {
    C.ENCODING_PCM_16BIT -> "PCM 16 bit"
    C.ENCODING_PCM_24BIT -> "PCM 24 bit"
    C.ENCODING_PCM_32BIT -> "PCM 32 bit"
    C.ENCODING_PCM_FLOAT -> stringResource(R.string.audio_info_encoding_name_1)
    0 -> null
    else -> stringResource(R.string.audio_info_encoding_name_2, encoding)
}

@Composable
private fun deviceType(type: Int) = when (type) {
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> stringResource(R.string.audio_info_device_type_1)
    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> stringResource(R.string.audio_info_device_type_2)
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> stringResource(R.string.audio_info_device_type_3)
    AudioDeviceInfo.TYPE_BLE_HEADSET -> stringResource(R.string.audio_info_device_type_4)
    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> stringResource(R.string.audio_info_device_type_5)
    AudioDeviceInfo.TYPE_HDMI -> "HDMI"
    else -> stringResource(R.string.audio_info_device_type_6)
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
    val path by PlaybackBus.audio.collectAsState()
    val dsp by PlaybackBus.dsp.collectAsState()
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

    Sheet(stringResource(R.string.audio_info_on_audio_devices_removed_1), onDismiss) {
        SelectionContainer {
            Column {
                FileSection(track, header, path.sampleRate, path.channels)
                TagSection(library, track)
                Section(stringResource(R.string.audio_info_on_audio_devices_removed_2)) {
                    InfoRow(stringResource(R.string.audio_info_on_audio_devices_removed_3), path.codecs ?: path.mimeType)
                    InfoRow(stringResource(R.string.audio_info_on_audio_devices_removed_4), if (path.mimeType == "audio/raw") stringResource(R.string.audio_info_on_audio_devices_removed_5) else path.decoder)
                    InfoRow(stringResource(R.string.audio_info_on_audio_devices_removed_6), encodingName(path.outputEncoding))
                    InfoRow(stringResource(R.string.audio_info_on_audio_devices_removed_7), path.outputSampleRate.takeIf { it > 0 }?.let(TextRules::kHz))
                    InfoRow(stringResource(R.string.audio_info_on_audio_devices_removed_8), path.bufferBytes.takeIf { it > 0 }?.let { TextRules.size(it.toLong()) })
                    InfoRow(stringResource(R.string.audio_info_on_audio_devices_removed_9), if (libraryState.settings.hiRes) stringResource(R.string.audio_info_on_audio_devices_removed_10) else stringResource(R.string.audio_info_on_audio_devices_removed_11))
                    InfoRow(stringResource(R.string.audio_info_on_audio_devices_removed_12), if (dsp.bypass) stringResource(R.string.audio_info_on_audio_devices_removed_13) else stringResource(R.string.audio_info_on_audio_devices_removed_10))
                    InfoRow(stringResource(R.string.audio_info_on_audio_devices_removed_14), if (playbackState.playerState.speed == 1f) stringResource(R.string.audio_info_on_audio_devices_removed_15) else "${playbackState.playerState.speed}×")
                }
                Section(stringResource(R.string.audio_info_on_audio_devices_removed_16)) {
                    InfoRow(stringResource(R.string.audio_info_on_audio_devices_removed_17), device?.let { deviceType(it.type) })
                    InfoRow(stringResource(R.string.audio_info_on_audio_devices_removed_18), device?.productName?.toString())
                    InfoRow(stringResource(R.string.audio_info_on_audio_devices_removed_19), device?.sampleRates?.takeIf { it.isNotEmpty() }
                        ?.joinToString("、") { TextRules.kHz(it) })
                    InfoRow(
                        stringResource(R.string.audio_info_on_audio_devices_removed_20),
                        manager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()?.let(TextRules::kHz),
                    )
                }
                Text(
                    stringResource(R.string.audio_info_on_audio_devices_removed_21),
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
    Section(stringResource(R.string.audio_info_file_section_1)) {
        InfoRow(stringResource(R.string.audio_info_file_section_2), track.fileName)
        InfoRow(stringResource(R.string.audio_info_file_section_3), track.folderPath)
        InfoRow(stringResource(R.string.audio_info_file_section_4), track.size.takeIf { it > 0 }?.let(TextRules::size))
        InfoRow(stringResource(R.string.audio_info_file_section_5), track.durationMs.takeIf { it > 0 }?.let(TextRules::time))
        InfoRow(stringResource(R.string.audio_info_file_section_6), header?.container ?: Files.ext(track.fileName).uppercase())
        InfoRow(stringResource(R.string.audio_info_file_section_7), (header?.sampleRate ?: sampleRate).takeIf { it > 0 }?.let(TextRules::kHz))
        val bitDepth = header?.bitsPerSample?.takeIf { it > 0 }
        InfoRow(
            stringResource(R.string.audio_info_file_section_8),
            when {
                bitDepth == null -> null
                header?.isFloat == true -> stringResource(R.string.audio_info_bit_depth_float, bitDepth)
                else -> stringResource(R.string.audio_info_bit_depth, bitDepth)
            },
        )
        InfoRow(stringResource(R.string.audio_info_file_section_9), (header?.channels ?: channelCount).takeIf { it > 0 }?.let { channels(it) })
        InfoRow(stringResource(R.string.audio_info_file_section_10), bitrate(track))
        InfoRow(stringResource(R.string.audio_info_file_section_11), track.subtitleName)
    }
}

@Composable
private fun TagSection(library: LibraryViewModel?, track: Track, code: String? = null) {
    Section(stringResource(R.string.audio_info_tag_section_1)) {
        InfoRow(stringResource(R.string.audio_info_tag_section_2), track.title)
        InfoRow(stringResource(R.string.audio_info_tag_section_3), track.artist)
        InfoRow(stringResource(R.string.audio_info_tag_section_4), track.album)
        InfoRow(stringResource(R.string.audio_info_tag_section_5), track.albumArtist)
        InfoRow(stringResource(R.string.audio_info_tag_section_6), track.trackNo.takeIf { it > 0 }?.toString())
        InfoRow(stringResource(R.string.audio_info_tag_section_7), track.discNo.takeIf { it > 0 }?.toString())
        InfoRow(stringResource(R.string.audio_info_tag_section_8), track.year)
        InfoRow(stringResource(R.string.audio_info_tag_section_9), track.genre)
        InfoRow(stringResource(R.string.audio_info_tag_section_10), track.composer)
        InfoRow(stringResource(R.string.audio_info_tag_section_11), code ?: library?.workOf(track.uri)?.code)
    }
}

/** 任意曲目的标签与文件信息，无需先播放。 */
@Composable
internal fun TrackInfoSheet(library: LibraryViewModel, track: Track, onDismiss: () -> Unit) {
    val header by produceState<AudioHeader?>(null, track.uri) {
        value = library.header(track.uri)
    }
    Sheet(stringResource(R.string.audio_info_header_1), onDismiss) {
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
    Sheet(stringResource(R.string.audio_info_header_1), onDismiss) {
        SelectionContainer {
            Column {
                TagSection(null, track, code)
                FileSection(track, null)
            }
        }
    }
}
