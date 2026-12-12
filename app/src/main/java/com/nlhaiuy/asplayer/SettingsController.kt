package com.nlhaiuy.asplayer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nlhaiuy.asplayer.core.DspSettings
import com.nlhaiuy.asplayer.data.FloatingConfig
import com.nlhaiuy.asplayer.data.Settings
import com.nlhaiuy.asplayer.data.Store
import com.nlhaiuy.asplayer.playback.PlaybackBus

/**
 * 设置状态持有者，从 PlayerViewModel 拆出：应用设置、DSP、悬浮歌词的读写与落盘。
 * 设置变化引发的本地库动作（资料语言/联网资料开关、自动扫描）通过回调通知 ViewModel。
 */
class SettingsController(
    private val store: Store,
    /** 联网资料开关或资料语言变了：重建本地目录并补取资料。 */
    private val onInfoSettingsChanged: () -> Unit,
    /** 自动扫描刚打开且已有根目录：立刻扫一次。 */
    private val onAutoScanEnabled: () -> Unit,
) {
    var settings by mutableStateOf(store.settings)
        private set

    fun updateSettings(change: (Settings) -> Settings) {
        val old = settings
        val new = change(old)
        settings = new
        store.settings = new
        PlaybackBus.hiRes.value = new.hiRes
        if (new.onlineInfo != old.onlineInfo || new.infoLocale != old.infoLocale) {
            onInfoSettingsChanged()
        }
        if (new.autoScan && !old.autoScan) onAutoScanEnabled()
    }

    fun updateDsp(change: (DspSettings) -> DspSettings) {
        val new = change(PlaybackBus.dsp.value)
        PlaybackBus.dsp.value = new
        store.dsp = new
    }

    fun updateFloating(change: (FloatingConfig) -> FloatingConfig) {
        PlaybackBus.updateFloating(store, change)
    }
}
