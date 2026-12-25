package com.nlhaiuy.asplayer.playback

import com.nlhaiuy.asplayer.core.AccountScope
import com.nlhaiuy.asplayer.core.MediaSessionPolicy
import com.nlhaiuy.asplayer.core.PlaybackSchedule
import com.nlhaiuy.asplayer.core.Resume
import com.nlhaiuy.asplayer.core.SKIP_BACK
import com.nlhaiuy.asplayer.core.SKIP_FORWARD
import com.nlhaiuy.asplayer.core.OnlineMarks
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.WorkCode
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Process
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.runtime.snapshotFlow
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.nlhaiuy.asplayer.MainActivity
import com.nlhaiuy.asplayer.R
import com.nlhaiuy.asplayer.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** 定时关闭前的淡出时长；停止后进度退回淡出起点。 */
private const val SLEEP_FADE_MS = 30_000L
private const val ACTION_FLOATING_LYRICS = "com.nlhaiuy.asplayer.FLOATING_LYRICS"
private const val ACTION_FAVORITE = "com.nlhaiuy.asplayer.FAVORITE"

/** 开启高解析度时以 32 位浮点输出 24/32 位音源，倍速交给 AudioTrack 处理。 */
@OptIn(UnstableApi::class)
private class AsRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean,
    ): AudioSink = DspAudioSink(
        DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
            .build()
    )
}

/**
 * 通知动作顺序：收藏排最左，其余（上一首/播放/下一首/悬浮歌词）保持默认序。
 * Android 13+ 系统媒体控件按槽位排（上一首/播放/下一首/overflow×2），不读通知动作序，
 * 那里收藏在下一首之后、悬浮歌词之前——槽位是系统定的，应用改不了。
 */
@OptIn(UnstableApi::class)
private class FavoriteFirstNotificationProvider(context: Context) :
    DefaultMediaNotificationProvider(context) {
    override fun getMediaButtons(
        session: MediaSession,
        playerCommands: Player.Commands,
        mediaButtonPreferences: ImmutableList<CommandButton>,
        showPauseButton: Boolean,
    ): ImmutableList<CommandButton> {
        val buttons = super.getMediaButtons(session, playerCommands, mediaButtonPreferences, showPauseButton)
        val favorite = buttons.firstOrNull { it.sessionCommand?.customAction == ACTION_FAVORITE }
            ?: return buttons
        return ImmutableList.copyOf(listOf(favorite) + buttons.filter { it !== favorite })
    }
}

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private companion object {
        /** 距离结束还剩这么久时开始预加载下一首。 */
        const val PRELOAD_BEFORE_END_MS = 30_000L
    }

    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var store: Store
    private val container get() = (application as com.nlhaiuy.asplayer.AsplayerApp).container
    private var lyrics: FloatingLyricsController? = null
    private var pausedAt = 0L

    override fun onCreate() {
        super.onCreate()
        store = container.store
        // 设置单一数据源（审计 16）：订 SettingsRepository，不再读 Store 另算一份。
        // 冷启动服务先起时 store 还没灌入：播放器先按默认高清建，灌入后
        // hiRes/floating/dsp 经总线纠正（hiRes 变化走下方 rebuild），
        // 仓库触碰（本地库/账号/站点架/悬浮歌词）一律延后到 ready，
        // 免得把空镜像缓存成真值。设置生效时机不回退：界面改设置经仓库
        // 立即发射到这里，不等落盘回读。
        PlaybackBus.hiRes.value = container.settings.current.hiRes
        player = createPlayer(PlaybackBus.hiRes.value)
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
        val activity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        setMediaNotificationProvider(FavoriteFirstNotificationProvider(this))
        session = MediaSession.Builder(this, player)
            .setSessionActivity(activity)
            .setCallback(object : MediaSession.Callback {
                // 控制器授权（审计 22）：只接受 trusted（本应用/系统通知与媒体控件/
                // 蓝牙/车机，Media3 isTrusted 语义），普通第三方应用直接拒绝；
                // 自定义命令（收藏改账号数据、悬浮歌词）只授予本应用与系统，
                // 蓝牙/车机只有标准播放控制面。判定纯逻辑见 MediaSessionPolicy。
                override fun onConnect(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                ): MediaSession.ConnectionResult {
                    val info = controller.policyInfo()
                    if (!MediaSessionPolicy.acceptConnection(info, packageName, Process.myUid())) {
                        return MediaSession.ConnectionResult.reject()
                    }
                    val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    if (MediaSessionPolicy.allowCustomCommand(info, packageName, Process.myUid())) {
                        commands.add(lyricsCommand).add(favoriteCommand)
                    }
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(mediaSession)
                        .setAvailableSessionCommands(commands.build())
                        .build()
                }

                override fun onCustomCommand(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle,
                ): ListenableFuture<SessionResult> {
                    // 纵深校验：即使命令被授予过，执行时再验一次来源
                    if (!MediaSessionPolicy.allowCustomCommand(
                            controller.policyInfo(), packageName, Process.myUid(),
                        )
                    ) {
                        return Futures.immediateFuture(
                            SessionResult(SessionError.ERROR_PERMISSION_DENIED)
                        )
                    }
                    if (customCommand.customAction == ACTION_FAVORITE) {
                        toggleFavorite()
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    if (customCommand.customAction != ACTION_FLOATING_LYRICS) {
                        return super.onCustomCommand(mediaSession, controller, customCommand, args)
                    }
                    // 灌入完成前悬浮配置还是默认值，切换会把默认值写回覆盖真值：短暂忽略
                    if (!store.ready.value) {
                        return Futures.immediateFuture(
                            SessionResult(SessionResult.RESULT_SUCCESS)
                        )
                    }
                    val enabled = PlaybackBus.floating.value.enabled
                    if (!enabled && !Settings.canDrawOverlays(this@PlaybackService)) {
                        Toast.makeText(this@PlaybackService, this@PlaybackService.getString(R.string.playback_service_enabled_1), Toast.LENGTH_LONG).show()
                    } else {
                        container.settings.updateFloating {
                            it.copy(enabled = !enabled, locked = if (enabled) it.locked else false)
                        }
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                // 跨进程传递时 URI 会被剥离，这里用 mediaId 还原（审计 22：
                // URI scheme 白名单，本应用/系统可用本地与网络地址，
                // 其余 trusted 控制器只许 https，不借播放器读本地文件）
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> {
                    val info = controller.policyInfo()
                    return Futures.immediateFuture(
                        mediaItems
                            .filter {
                                MediaSessionPolicy.allowMediaUri(
                                    info, packageName, Process.myUid(), it.mediaId,
                                )
                            }
                            .map { it.buildUpon().setUri(it.mediaId).build() }
                            .toMutableList()
                    )
                }
            })
            .build()

        updateButtons()
        scope.launch { PlaybackBus.floating.collect { updateButtons(); lyrics?.refresh() } }
        // 字幕套用/切换来源经总线单源通知悬浮歌词立即跟随，不等播放器事件
        scope.launch { PlaybackBus.subtitleCues.collect { lyrics?.refresh() } }
        // ASMRONE 收藏与详情页共享 PlaybackBus 记录：详情加入列表勾选我标记的、
        // 卡片长按等路径改动后通知图标立即跟随，不等切歌
        scope.launch { PlaybackBus.asmrFavorite.collect { updateButtons() } }
        scope.launch { PlaybackBus.hiRes.drop(1).collect { rebuild(it) } }
        // 定时关闭/A-B 循环/进度保存/预加载：状态变化与播放器事件重排定点唤醒，不轮询
        scope.launch { PlaybackBus.sleep.collect { reschedule() } }
        scope.launch { PlaybackBus.abLoop.collect { reschedule() } }
        // 设置订仓库单源（审计 16）：界面改设置立即重排，不等落盘回读
        scope.launch { container.settings.settings.collect { reschedule() } }
        reschedule()
        // 仓库触碰延后到灌入完成（审计 16/45）：本地库/账号/站点架/悬浮歌词
        // 都在 ready 后才构造或订阅，空镜像不进缓存；站点架只订已建的，
        // 新建时经 createdBrowses 补订，不为通知图标提前建站。
        scope.launch {
            store.awaitReady()
            PlaybackBus.floating.value = store.floating
            PlaybackBus.dsp.value = store.dsp
            player.setPlaybackSpeed(store.speed)
            lyrics = FloatingLyricsController(
                this@PlaybackService, store, container.library, container.scanner,
                { player }, scope,
                updateFloating = { change -> container.settings.updateFloating(change) },
            )
            // 本地收藏在应用内被切换时，通知图标跟着刷新
            launch { container.library.localFavorites.collect { updateButtons() } }
            // 站点收藏与详情页读同一份内存收藏架：直接订阅架本身，
            // 详情/长按/收藏页切换时乐观更新先行，图标立即跟随；
            // 走 Room 流会与收藏架自身的回载竞态，图标可能读到旧架后不再刷新
            val observed = mutableSetOf<String>()
            launch {
                container.online.createdBrowses.collect { created ->
                    for (key in created) {
                        if (key !in listOf("jp", "a18", "jasmr") || !observed.add(key)) continue
                        val browse = container.online.browseIfCreated(key) ?: continue
                        launch {
                            snapshotFlow { browse.favorites.map { it.key } }
                                .collect { updateButtons() }
                        }
                    }
                }
            }
            // 账号切换后旧账号的收藏缓存作废，重新按当前账号拉取
            launch {
                container.account.account.collect {
                    asmrMarks.clear()
                    PlaybackBus.asmrFavorite.value = emptyMap()
                    updateButtons()
                }
            }
            launch(Dispatchers.IO) { container.library.load() }
            updateButtons()
            lyrics?.refresh()
            reschedule()
        }
    }

    private val lyricsCommand = SessionCommand(ACTION_FLOATING_LYRICS, Bundle.EMPTY)
    private val favoriteCommand = SessionCommand(ACTION_FAVORITE, Bundle.EMPTY)

    private fun MediaSession.ControllerInfo.policyInfo() = MediaSessionPolicy.Controller(
        packageName = packageName,
        uid = uid,
        isTrusted = isTrusted,
        isPackageNameVerified = isPackageNameVerified,
    )

    /** 当前 ASMRONE 账号空间（站点地址+账号），收藏事件按它归属（审计 11）。 */
    private fun asmrScope(): String =
        AccountScope.of(container.account.host, container.account.current)

    /** ASMRONE 当前作品的账号状态缓存（收藏=我标记的系统列表），按账号空间+作品存，切歌时按需拉取。 */
    private val asmrMarks = HashMap<Pair<String, Long>, OnlineMarks>()

    /** 当前播放作品的收藏目标：按所在分区镜像详情页收藏语义。 */
    private sealed interface FavoriteTarget {
        data class Local(val workKey: String) : FavoriteTarget
        data class Site(val siteKey: String, val post: SitePost) : FavoriteTarget
        data class Asmr(val workId: Long, val code: String) : FavoriteTarget
        /** EMOE 无收藏（进度够用）或没有当前作品：按钮禁用。 */
        data object None : FavoriteTarget
    }

    private fun favoriteTarget(): FavoriteTarget {
        // 灌入完成前不触碰仓库（审计 16）：按钮先禁用，ready 后 updateButtons 纠正
        if (!store.ready.value) return FavoriteTarget.None
        val uri = player.currentMediaItem?.mediaId ?: return FavoriteTarget.None
        container.library.sitePost(uri)?.let { (key, post) ->
            return if (key == "emoe") FavoriteTarget.None else FavoriteTarget.Site(key, post)
        }
        container.library.workOf(uri)?.let { return FavoriteTarget.Local(it.key) }
        val code = container.library.find(uri)?.let { WorkCode.find(it.folderPath) }
            ?: return FavoriteTarget.None
        val id = code.filter { it.isDigit() }.toLongOrNull() ?: return FavoriteTarget.None
        return FavoriteTarget.Asmr(id, code)
    }

    private fun isFavorited(target: FavoriteTarget): Boolean = when (target) {
        is FavoriteTarget.Local -> target.workKey in container.library.localFavorites.value
        is FavoriteTarget.Site -> container.online.browse(target.siteKey)?.isFavorite(target.post) == true
        // 共享记录优先：详情页刚改的收藏以它为准，本地 marks 缓存可能还没更新
        is FavoriteTarget.Asmr -> PlaybackBus.asmrFavorite.value[target.workId]
            ?.takeIf { it.scope == asmrScope() }?.favorite
            ?: (asmrMarks[asmrScope() to target.workId]?.favorite == true)
        FavoriteTarget.None -> false
    }

    /**
     * 通知按钮：收藏 + 悬浮歌词同为 overflow 槽，收藏在前。
     * 系统媒体控件五槽固定为上一首/播放/下一首/收藏/悬浮歌词；
     * 通知动作经 [FavoriteFirstNotificationProvider] 把收藏排最左。
     * EMOE/无当前作品/ASMRONE 未登录时收藏禁用（media3 把禁用按钮从通知布局剔除，
     * 其余按钮位置不变）。图标实心=已收藏、空心=未收藏。
     */
    private fun updateButtons() {
        val target = favoriteTarget()
        val enabled = target !is FavoriteTarget.None &&
            (target !is FavoriteTarget.Asmr || container.account.current != null)
        val favorited = enabled && isFavorited(target)
        if (target is FavoriteTarget.Asmr && enabled && (asmrScope() to target.workId) !in asmrMarks) {
            val scopeAtFetch = asmrScope()
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) { container.onlineClient.marks(target.workId) }
                }.onSuccess { marks ->
                    // 拉取途中换了账号/地址：旧空间结果只进旧空间缓存，不回填当前按钮
                    asmrMarks[scopeAtFetch to target.workId] = marks
                    if (asmrScope() == scopeAtFetch) updateButtons()
                }
            }
        }
        val lyricsEnabled = PlaybackBus.floating.value.enabled
        session?.setMediaButtonPreferences(
            listOf(
                CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                    .setCustomIconResId(
                        if (favorited) R.drawable.ic_favorite_rounded_fill1
                        else R.drawable.ic_favorite_rounded_fill0
                    )
                    .setDisplayName(if (favorited) this.getString(R.string.playback_service_lyrics_enabled_1) else this.getString(R.string.playback_service_lyrics_enabled_2))
                    .setSessionCommand(favoriteCommand)
                    .setSlots(CommandButton.SLOT_OVERFLOW)
                    .setEnabled(enabled)
                    .build(),
                CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                    .setCustomIconResId(if (lyricsEnabled) R.drawable.ic_lyrics_on else R.drawable.ic_lyrics_off)
                    .setDisplayName(if (lyricsEnabled) this.getString(R.string.floating_lyrics_window_buttons_5) else this.getString(R.string.playback_service_lyrics_enabled_3))
                    .setSessionCommand(lyricsCommand)
                    .setSlots(CommandButton.SLOT_OVERFLOW)
                    .build(),
            )
        )
    }

    /** 点按收藏只切换收藏，不打断播放；语义与所在分区详情页一致。 */
    private fun toggleFavorite() {
        when (val target = favoriteTarget()) {
            is FavoriteTarget.Local -> container.library.toggleLocalFavorite(target.workKey)
            is FavoriteTarget.Site -> {
                container.online.browse(target.siteKey)?.toggleFavorite(target.post)
                updateButtons()
            }
            is FavoriteTarget.Asmr -> {
                if (container.account.current == null) return
                // 本次切换绑定的账号空间（审计 11）：途中换账号就中止，
                // 不拿新账号令牌改旧空间的收藏；云端已改完的按原空间记事件
                val scopeAtToggle = asmrScope()
                scope.launch {
                    try {
                        val marks = asmrMarks[scopeAtToggle to target.workId]
                            ?: withContext(Dispatchers.IO) { container.onlineClient.marks(target.workId) }
                        if (asmrScope() != scopeAtToggle) return@launch
                        val list = marks.lists.firstOrNull { it.first.name == "__SYS_PLAYLIST_MARKED" }?.first
                            ?: return@launch
                        // 当前状态以共享记录为准（详情页可能刚改过），缓存只提供列表 id
                        val has = PlaybackBus.asmrFavorite.value[target.workId]
                            ?.takeIf { it.scope == scopeAtToggle }?.favorite ?: marks.favorite
                        withContext(Dispatchers.IO) {
                            if (has) container.onlineClient.removeFromPlaylist(list.id, target.workId)
                            else container.onlineClient.addToPlaylist(list.id, target.code)
                        }
                        asmrMarks[scopeAtToggle to target.workId] = marks.copy(
                            lists = marks.lists.map { if (it.first.id == list.id) it.first to !has else it }
                        )
                        // 写共享记录（带空间），详情页订阅后同步更新勾选并落成员真源
                        PlaybackBus.noteAsmrFavorite(target.workId, !has, scopeAtToggle)
                        if (asmrScope() == scopeAtToggle) updateButtons()
                    } catch (e: Exception) {
                        Toast.makeText(
                            this@PlaybackService,
                            e.message ?: this@PlaybackService.getString(R.string.playback_service_has_1),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            }
            FavoriteTarget.None -> Unit
        }
    }

    private fun createPlayer(hiRes: Boolean): ExoPlayer {
        val renderers = AsRenderersFactory(this)
            .setEnableAudioFloatOutput(hiRes)
            .setEnableAudioOutputPlaybackParameters(hiRes)
            .setEnableDecoderFallback(true)
        val player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(container.audioCache.factory(this)))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(SKIP_BACK * 1000L)
            .setSeekForwardIncrementMs(SKIP_FORWARD * 1000L)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.setPlaybackSpeed(store.speed)
        player.addListener(playerListener(player))
        player.addAnalyticsListener(analytics)
        return player
    }

    /** 当前音频输出里没有耳机、蓝牙、USB 等外接设备，只剩手机自己的扬声器。 */
    private fun speakerOnly(): Boolean {
        val external = intArrayOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL,
            AudioDeviceInfo.TYPE_DOCK, AudioDeviceInfo.TYPE_AUX_LINE,
        )
        val outputs = getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.none { it.type in external }
    }

    private fun notifySpeaker() {
        Toast.makeText(this, this.getString(R.string.playback_service_notify_speaker_1), Toast.LENGTH_LONG).show()
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            // 耳机被拔掉或蓝牙断开后，声音会转到扬声器
            if (container.settings.current.pauseOnSpeaker && player.playWhenReady && speakerOnly()) {
                player.playWhenReady = false
                notifySpeaker()
            }
        }
    }

    /** 输出模式只能在创建播放器时指定，切换时原地换一个播放器。 */
    private fun rebuild(hiRes: Boolean) {
        val old = player
        val items = List(old.mediaItemCount) { old.getMediaItemAt(it) }
        val index = old.currentMediaItemIndex
        val position = old.currentPosition
        val playing = old.playWhenReady
        PlaybackBus.audio.value = AudioPath()
        val new = createPlayer(hiRes)
        new.repeatMode = old.repeatMode
        new.shuffleModeEnabled = old.shuffleModeEnabled
        if (items.isNotEmpty()) {
            new.setMediaItems(items, index, position)
            new.prepare()
        }
        old.playWhenReady = false
        player = new
        session?.player = new
        old.release()
        new.playWhenReady = playing
        reschedule()
    }

    private var prefetchJob: kotlinx.coroutines.Job? = null
    private var prefetched: String? = null

    /** 把下一首在线音频的开头一段下载进缓存，切歌时直接从缓存起播。 */
    private fun prefetchNext(source: ExoPlayer) {
        if (source !== player) return
        val next = source.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET } ?: return
        val uri = source.getMediaItemAt(next).mediaId
        if (!uri.startsWith("http") || uri == prefetched) return
        prefetched = uri
        prefetchJob?.cancel()
        prefetchJob = scope.launch(Dispatchers.IO) {
            val task = container.audioCache.Prefetch(this@PlaybackService, uri)
            val handle = coroutineContext[kotlinx.coroutines.Job]!!.invokeOnCompletion { task.cancel() }
            try {
                task.run()
            } catch (_: Exception) {
                // 网络中断或被取消：下次切歌时会重试
                if (prefetched == uri) prefetched = null
            } finally {
                handle.dispose()
            }
        }
    }

    private fun playerListener(source: ExoPlayer) = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            lyrics?.refresh()
            // 播放/暂停/拖动/倍速/缓冲/切歌都经这里：重排定点唤醒
            if (source === this@PlaybackService.player) reschedule()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            PlaybackBus.abLoop.value = AbLoop()
            if (source === player) updateButtons()
            mediaItem?.let {
                store.lastTrack = it.mediaId
                if (source.playWhenReady) markPlayed(it.mediaId)
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                PlaybackBus.sleep.value = SleepMode.Off
            }
            if (!playWhenReady) {
                pausedAt = SystemClock.elapsedRealtime()
                savePosition()
                reschedule()
                return
            }
            lastSaveElapsedMs = SystemClock.elapsedRealtime()
            if (source === player && container.settings.current.pauseOnSpeaker && speakerOnly()) {
                source.playWhenReady = false
                notifySpeaker()
                return
            }
            source.currentMediaItem?.let { markPlayed(it.mediaId) }
            // 停顿较久后继续时回退 3 秒，接得上内容（固定值，无设置项）
            val rewind = 3_000L
            if (pausedAt > 0 && SystemClock.elapsedRealtime() - pausedAt > 30_000) {
                source.seekTo((source.currentPosition - rewind).coerceAtLeast(0))
            }
            pausedAt = 0
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                source.currentMediaItem?.let { finish(it.mediaId) }
                PlaybackBus.sleep.value = SleepMode.Off
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            val old = oldPosition.mediaItem ?: return
            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                finish(old.mediaId)
            } else if (old.mediaId != newPosition.mediaItem?.mediaId && oldPosition.positionMs > 5_000) {
                store.savePosition(old.mediaId, oldPosition.positionMs)
            }
            // 拖动后立刻存新位置（事件保存，不等定点）
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                newPosition.mediaItem?.let { savePositionAt(it.mediaId, newPosition.positionMs) }
            }
            if (source === player) reschedule()
        }
    }

    private val analytics = object : AnalyticsListener {
        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            PlaybackBus.audio.value = PlaybackBus.audio.value.copy(
                mimeType = format.sampleMimeType,
                codecs = format.codecs,
                sampleRate = format.sampleRate.coerceAtLeast(0),
                channels = format.channelCount.coerceAtLeast(0),
                bitrate = format.bitrate.coerceAtLeast(0),
            )
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            PlaybackBus.audio.value = PlaybackBus.audio.value.copy(decoder = decoderName)
        }

        override fun onAudioTrackInitialized(
            eventTime: AnalyticsListener.EventTime,
            audioTrackConfig: AudioSink.AudioTrackConfig,
        ) {
            PlaybackBus.audio.value = PlaybackBus.audio.value.copy(
                outputEncoding = audioTrackConfig.encoding,
                outputSampleRate = audioTrackConfig.sampleRate,
                bufferBytes = audioTrackConfig.bufferSize,
            )
        }
    }

    private fun markPlayed(uri: String) {
        if (!store.ready.value) return
        // 只记本地曲目：最近播放与该作品的上次曲目一并更新，在线曲目不污染本地记录
        container.library.snapshot.value.byUri[uri]?.let {
            store.markPlayed(it.workKey)
            store.saveWorkLastTrack(it.workKey, uri)
        }
    }

    private fun finish(uri: String) {
        store.savePosition(uri, 0L)
        store.markFinished(uri)
    }

    private var scheduleJob: Job? = null
    private var lastSaveElapsedMs = 0L

    /**
     * 定点调度（替代 200ms 轮询监控）：按距各目标的时间算最近一次唤醒，
     * 事件到达（播放/暂停/拖动/倍速/切歌/缓冲/设置与定时、A-B 状态变化）就重排。
     * 目标：定时关闭到点与淡出步进、A-B 边界、进度定点保存、下一首预加载窗口。
     * 熄屏后依然有效（服务内协程 delay）。
     */
    private fun reschedule() {
        scheduleJob?.cancel()
        if (!::player.isInitialized) return
        val sleep = PlaybackBus.sleep.value
        player.pauseAtEndOfMediaItems = sleep == SleepMode.EndOfTrack
        if (handleSleepExpiry()) return
        updateSleepVolume()
        if (handleAbLoop()) return
        val now = SystemClock.elapsedRealtime()
        val playing = player.isPlaying
        val speed = player.playbackParameters.speed
        val position = player.currentPosition
        val delays = mutableListOf<Long>()
        if (sleep is SleepMode.After) {
            val left = sleep.deadlineElapsedMs - now
            // 淡出窗外睡到淡出起点；淡出窗内 250ms 步进调音量（只在最后 30 秒）
            delays += if (left > SLEEP_FADE_MS) left - SLEEP_FADE_MS
            else minOf(250L, left.coerceAtLeast(1L))
        }
        val loop = PlaybackBus.abLoop.value
        val loopStart = loop.startMs
        val loopEnd = loop.endMs
        if (loopStart != null && loopEnd != null && loopEnd > loopStart) {
            PlaybackSchedule.delayUntilPosition(loopEnd, position, speed, playing)
                ?.let { delays += it }
        }
        if (playing) {
            delays += PlaybackSchedule.saveDelayMs(lastSaveElapsedMs, now)
            if (container.settings.current.preloadNext && player.duration > 0) {
                val target = player.duration - PRELOAD_BEFORE_END_MS
                if (position >= target) prefetchNext(player)
                else PlaybackSchedule.delayUntilPosition(target, position, speed, playing)
                    ?.let { delays += it }
            }
        }
        val delayMs = delays.minOrNull() ?: return
        scheduleJob = scope.launch {
            delay(delayMs.coerceAtLeast(1L))
            onScheduleWake()
        }
    }

    /** 定点唤醒：逐项检查到期目标，处理完重排下一次。 */
    private fun onScheduleWake() {
        if (handleSleepExpiry()) return
        updateSleepVolume()
        if (handleAbLoop()) return
        val now = SystemClock.elapsedRealtime()
        if (player.isPlaying &&
            PlaybackSchedule.saveDelayMs(lastSaveElapsedMs, now) <= 0L
        ) {
            savePosition()
            lastSaveElapsedMs = now
        }
        if (player.isPlaying && container.settings.current.preloadNext && player.duration > 0 &&
            player.duration - player.currentPosition <= PRELOAD_BEFORE_END_MS
        ) {
            prefetchNext(player)
        }
        reschedule()
    }

    /** 定时到点：暂停并退回淡出起点。返回 true 表示已处理（状态流会触发重排）。 */
    private fun handleSleepExpiry(): Boolean {
        val sleep = PlaybackBus.sleep.value as? SleepMode.After ?: return false
        if (sleep.deadlineElapsedMs - SystemClock.elapsedRealtime() > 0) return false
        val wasPlaying = player.isPlaying
        player.pause()
        // 淡出时多半已经睡着，退回淡出起点方便下次接着听
        if (wasPlaying) {
            player.seekTo((player.currentPosition - SLEEP_FADE_MS).coerceAtLeast(0))
            savePosition()
        }
        if (player.volume != 1f) player.volume = 1f
        PlaybackBus.sleep.value = SleepMode.Off
        return true
    }

    private fun updateSleepVolume() {
        val sleep = PlaybackBus.sleep.value
        val volume = if (sleep is SleepMode.After) {
            PlaybackSchedule.sleepVolume(
                sleep.deadlineElapsedMs - SystemClock.elapsedRealtime(), SLEEP_FADE_MS,
            )
        } else 1f
        if (player.volume != volume) player.volume = volume
    }

    /** A-B 到达 B 点回跳 A 点。返回 true 表示已回跳（拖动事件会触发重排）。 */
    private fun handleAbLoop(): Boolean {
        val loop = PlaybackBus.abLoop.value
        val start = loop.startMs ?: return false
        val end = loop.endMs ?: return false
        if (end <= start || player.currentPosition < end) return false
        player.seekTo(start)
        return true
    }

    private fun savePosition() {
        val item = player.currentMediaItem ?: return
        if (player.playbackState != Player.STATE_READY) return
        savePositionAt(item.mediaId, player.currentPosition)
        lastSaveElapsedMs = SystemClock.elapsedRealtime()
    }

    private fun savePositionAt(uri: String, position: Long) {
        val duration = player.duration
        // 距结尾不足 10 秒视为已听完（与控制器切歌存进度同一判断）
        if (duration != C.TIME_UNSET && Resume.nearEnd(position, duration)) finish(uri)
        else store.savePosition(uri, position)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) {
            savePosition()
            stopSelf()
        }
    }

    override fun onDestroy() {
        scheduleJob?.cancel()
        prefetchJob?.cancel()
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(deviceCallback)
        savePosition()
        scope.cancel()
        lyrics?.release()
        lyrics = null
        session?.release()
        session = null
        player.release()
        PlaybackBus.sleep.value = SleepMode.Off
        PlaybackBus.audio.value = AudioPath()
        super.onDestroy()
    }
}
