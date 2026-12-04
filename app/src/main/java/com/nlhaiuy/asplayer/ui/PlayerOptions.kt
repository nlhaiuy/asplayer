package com.nlhaiuy.asplayer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.playback.PlaybackControls

/** 次要功能收进底部面板，让播放页保持简洁。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerOptions(model: PlayerViewModel, onDismiss: () -> Unit) {
    val state = model.state
    val loop by PlaybackControls.abLoop.collectAsStateWithLifecycle()
    val pickSubtitle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.loadManualSubtitle(it)
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp),
        ) {
            Label("播放速度")
            Chips {
                listOf(0.5f, 0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 2f).forEach {
                    FilterChip(state.speed == it, { model.setSpeed(it) }, { Text("$it×") })
                }
            }
            Label("播放顺序")
            Chips {
                FilterChip(state.shuffle, model::toggleShuffle, { Text("随机播放") })
                FilterChip(
                    state.repeatMode != Player.REPEAT_MODE_OFF,
                    model::cycleRepeat,
                    {
                        Text(
                            when (state.repeatMode) {
                                Player.REPEAT_MODE_ONE -> "单曲循环"
                                Player.REPEAT_MODE_ALL -> "列表循环"
                                else -> "循环关闭"
                            }
                        )
                    },
                )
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
            Label("歌词时间 %+.1f 秒".format(model.lyricOffset / 1000f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ model.adjustLyricOffset(-500) }) { Text("延后 0.5 秒") }
                TextButton({ model.adjustLyricOffset(500) }) { Text("提前 0.5 秒") }
                TextButton({ pickSubtitle.launch(arrayOf("*/*")) }) { Text("换字幕") }
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        Modifier.padding(top = 12.dp, bottom = 4.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp,
    )
}

@Composable
private fun Chips(content: @Composable () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}
