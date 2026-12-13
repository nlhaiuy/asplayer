package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.core.DspSettings
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import com.nlhaiuy.asplayer.diagnostics.UiRecorder
import com.nlhaiuy.asplayer.playback.PlaybackBus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 设置的单一数据源（官方 UDF：Repository 持有状态，ViewModel 只转发事件）。
 * 应用设置、DSP、悬浮歌词的读写与落盘都在这里；设置变化引发的副作用
 * （资料重建、自动扫描、列表过滤）由各 ViewModel 订阅 [settings] 处理。
 */
class SettingsRepository(private val store: Store) {
    private val _settings = MutableStateFlow(store.settings)

    init {
        DebugLog.enabled = _settings.value.debugLog
        UiRecorder.enabled = _settings.value.debugLog
    }
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    val current: Settings get() = _settings.value

    fun update(change: (Settings) -> Settings) {
        val new = change(_settings.value)
        _settings.value = new
        store.settings = new
        DebugLog.enabled = new.debugLog
        UiRecorder.enabled = new.debugLog
        PlaybackBus.hiRes.value = new.hiRes
    }

    fun updateDsp(change: (DspSettings) -> DspSettings) {
        val new = change(PlaybackBus.dsp.value)
        PlaybackBus.dsp.value = new
        store.dsp = new
    }

    fun updateFloating(change: (FloatingConfig) -> FloatingConfig) {
        PlaybackBus.updateFloating(store, change)
    }

    /** 启动期把存下来的 DSP/悬浮歌词/高清设置灌进播放总线。 */
    fun restorePlaybackBus() {
        PlaybackBus.floating.value = store.floating
        PlaybackBus.dsp.value = store.dsp
        PlaybackBus.hiRes.value = current.hiRes
    }
}
