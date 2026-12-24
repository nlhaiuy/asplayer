package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.core.DspSettings
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import com.nlhaiuy.asplayer.playback.PlaybackBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 设置的单一数据源（官方 UDF：Repository 持有状态，ViewModel 只转发事件）。
 * 应用设置、DSP、悬浮歌词的读写与落盘都在这里；设置变化引发的副作用
 * （资料重建、自动扫描、列表过滤）由各 ViewModel 订阅 [settings] 处理。
 * 播放服务也订这一份（审计 16：删 Store.settingsFlow 双源），界面改设置
 * 立即生效，不再等落盘回读。
 *
 * 冷启动（审计 16）：Store 异步灌入，ready 前 [settings] 是默认值；
 * 灌入完成时整份换成磁盘真值。ready 前的 update 不套在默认值上
 * （那会把其余设置写回默认覆盖磁盘），排队到灌入后按序套到真值上。
 * 界面由启动屏等 ready 后才组合，首帧读到的就是真值。
 */
class SettingsRepository(private val store: Store) {
    private val _settings = MutableStateFlow(store.settings)
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    /**
     * [settings] 已是磁盘真值。仓库若在 Store 灌入完成前被构造（播放服务先起），
     * 初值是默认值，灌入后整份换真值时才置真；界面首帧门控据此等真值，
     * 主题/字号/封面取色开关不闪默认值。构造时已灌入则直接为真。
     */
    private val _loaded = MutableStateFlow(store.ready.value)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    val current: Settings get() = _settings.value

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queueLock = Any()
    private val queued = ArrayDeque<() -> Unit>()

    init {
        DebugLog.enabled = _settings.value.debugLog
        if (!store.ready.value) {
            scope.launch {
                store.awaitReady()
                _settings.value = store.settings
                _loaded.value = true
                DebugLog.enabled = _settings.value.debugLog
                PlaybackBus.hiRes.value = _settings.value.hiRes
                PlaybackBus.floating.value = store.floating
                PlaybackBus.dsp.value = store.dsp
                // 排队的更新在真值之上按序执行（此时 ready 已真，直接走正路）
                while (true) {
                    val next = synchronized(queueLock) {
                        if (queued.isEmpty()) null else queued.removeFirst()
                    } ?: break
                    next()
                }
            }
        }
    }

    /** ready 前排队、ready 后立即执行，保证更新永远套在磁盘真值上。 */
    private fun runWhenReady(action: () -> Unit) {
        // 服务线程也会改悬浮配置：入队与排空互斥，ready 判断与入队同锁防漏执行
        val runNow = synchronized(queueLock) {
            if (store.ready.value) true else {
                queued.addLast(action)
                false
            }
        }
        if (runNow) action()
    }

    fun update(change: (Settings) -> Settings) = runWhenReady {
        val new = change(_settings.value)
        _settings.value = new
        store.settings = new
        DebugLog.enabled = new.debugLog
        PlaybackBus.hiRes.value = new.hiRes
    }

    fun updateDsp(change: (DspSettings) -> DspSettings) = runWhenReady {
        val new = change(PlaybackBus.dsp.value)
        PlaybackBus.dsp.value = new
        store.dsp = new
    }

    fun updateFloating(change: (FloatingConfig) -> FloatingConfig) = runWhenReady {
        PlaybackBus.updateFloating(store, change)
    }

    /** 启动期把存下来的 DSP/悬浮歌词/高清设置灌进播放总线（ready 前延后到灌入完成）。 */
    fun restorePlaybackBus() = runWhenReady {
        PlaybackBus.floating.value = store.floating
        PlaybackBus.dsp.value = store.dsp
        PlaybackBus.hiRes.value = current.hiRes
    }
}
