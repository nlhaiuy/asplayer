package com.nlhaiuy.asplayer

import android.app.Application
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.nlhaiuy.asplayer.core.AudioHeader
import com.nlhaiuy.asplayer.core.Fields
import com.nlhaiuy.asplayer.core.SearchSyntax
import com.nlhaiuy.asplayer.core.Work
import com.nlhaiuy.asplayer.core.WorkInfo
import com.nlhaiuy.asplayer.core.DspSettings
import com.nlhaiuy.asplayer.core.WorkCode
import com.nlhaiuy.asplayer.data.AppContainer
import com.nlhaiuy.asplayer.data.FloatingConfig
import com.nlhaiuy.asplayer.data.LibraryCatalog
import com.nlhaiuy.asplayer.data.LibraryRepository
import com.nlhaiuy.asplayer.data.PlaybackRepository
import com.nlhaiuy.asplayer.data.Settings
import com.nlhaiuy.asplayer.data.SettingsRepository
import com.nlhaiuy.asplayer.data.Storage
import com.nlhaiuy.asplayer.data.WorkInfoRepository
import com.nlhaiuy.asplayer.data.scanWarningMessage
import com.nlhaiuy.asplayer.ui.text
import com.nlhaiuy.asplayer.playback.AudioCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 界面展示用的作品：本地文件加上 DLsite 资料。 */
data class WorkItem(
    val work: Work,
    val code: String?,
    val info: WorkInfo?,
    val cover: String?,
    val customCover: Boolean,
) {
    val key: String get() = work.key
    val title: String get() = info?.title ?: work.folderName
    val voices: List<String>
        get() = info?.voices?.takeIf { it.isNotEmpty() }
            ?: work.tracks.mapNotNull { it.artist }.distinct().take(4)
    val circle: String? get() = info?.circle ?: work.tracks.firstNotNullOfOrNull { it.albumArtist }
    val subtitle: com.nlhaiuy.asplayer.core.UiText
        get() {
            val joined = listOfNotNull(circle, voices.joinToString("、").takeIf { it.isNotEmpty() })
                .distinct()
                .joinToString(" · ")
            return if (joined.isEmpty()) {
                com.nlhaiuy.asplayer.core.UiText.Res(R.string.library_view_model_subtitle_1, listOf(work.tracks.size))
            } else {
                com.nlhaiuy.asplayer.core.UiText.Raw(joined)
            }
        }
    val durationMs: Long get() = work.tracks.sumOf { it.durationMs }

    /** 支持多个词条（空格分隔），语法见 [SearchSyntax]。 */
    fun matches(query: String): Boolean {
        val terms = SearchSyntax.parse(query)
        if (terms.isEmpty()) return true
        return SearchSyntax.matches(
            terms,
            Fields(title, code, circle, voices, info?.tags.orEmpty(), listOfNotNull(work.folderName, info?.series)),
        )
    }
}

/**
 * 本地库的不可变界面状态（官方 UDF：单一 UiState + StateFlow）。
 * 目录、根目录、已听/最近播放、本地收藏、资料语言、设置来自 Repository 的共享状态，
 * 这里镜像进 UiState；扫描/取资料的进度与小分区是本地库页自己的状态；搜索词在搜索下钻目的地里。
 */
data class LibraryUiState(
    val settings: Settings = Settings(),
    val catalog: LibraryCatalog = LibraryCatalog(),
    val loading: Boolean = true,
    val scanning: Boolean = false,
    val fetching: Boolean = false,
    /** 各作品单独选择的资料语言。 */
    val locales: Map<String, String> = emptyMap(),
    val roots: Set<String> = emptySet(),
    val finished: Set<String> = emptySet(),
    val playedAt: Map<String, Long> = emptyMap(),
    val positions: Map<String, Long> = emptyMap(),
    val lastTrack: String? = null,
    /** 每部作品自己的上次曲目（作品 key → 曲目 uri）。 */
    val workLastTracks: Map<String, String> = emptyMap(),
    /** 收藏的本地作品 key。 */
    val localFavorites: Set<String> = emptySet(),
    /** 分区根小分区：all 全部 / favorites 收藏 / history 历史，页内状态不进导航栈。 */
    val shelf: String = "all",
    /** 作品页的返回栈镜像（系列快照、本地搜索返回要用）；顶层导航由界面层 Navigator 操作。 */
    val openWorks: List<String> = emptyList(),
) {
    val works: List<WorkItem> get() = catalog.works
}

/**
 * 资料补全期是否该重建目录（审计 19）：距上次重建满 [intervalMs] 才重建，
 * 首部（lastRebuildAtMs=0）立即重建。纯逻辑，可测。
 */
internal fun shouldRebuildDuringFetch(
    lastRebuildAtMs: Long,
    nowMs: Long,
    intervalMs: Long = 2_000L,
): Boolean = lastRebuildAtMs <= 0L || nowMs - lastRebuildAtMs >= intervalMs

/**
 * 本地库 ViewModel（官方 UDF）：UiState 经 StateFlow 暴露，界面事件从这里进入。
 * 扫描、目录合成、联网资料在 [LibraryRepository]；设置变化引发的资料重建/自动扫描在这里编排。
 */
class LibraryViewModel(
    private val app: Application,
    private val library: LibraryRepository,
    private val settingsRepo: SettingsRepository,
    private val playbackRepo: PlaybackRepository,
    private val audioCache: AudioCache,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        LibraryUiState(
            settings = settingsRepo.current,
            locales = library.locales.value,
            roots = library.roots.value,
            finished = library.finished.value,
            playedAt = library.playedAt.value,
            positions = library.positions.value,
            lastTrack = library.lastTrack.value,
            workLastTracks = library.workLastTracks.value,
            localFavorites = library.localFavorites.value,
        )
    )
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    /**
     * 根部只需要的切片（审计 18）：设置（主题/字号/封面色/滑动诊断）与消息。
     * 目录/扫描/进度变化不再让 MainActivity/AppRoot 整树重组。
     * 设置镜像只留这一份（LibraryUiState.settings），OnlineUiState 不再镜像。
     */
    data class RootSlice(val settings: Settings)

    val rootSlice: StateFlow<RootSlice> = _uiState
        .map { RootSlice(it.settings) }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope, SharingStarted.Eagerly,
            RootSlice(_uiState.value.settings),
        )

    private fun update(transform: (LibraryUiState) -> LibraryUiState) = _uiState.update(transform)

    private val state: LibraryUiState get() = _uiState.value

    private var catalogJob: Job? = null
    private var fetchJob: Job? = null
    private var scanJob: Job? = null
    private var scanAgain = false
    private var lastScan = 0L
    private var foreground = false
    private var mediaChange: Job? = null
    private val mediaObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (!foreground) return
            mediaChange?.cancel()
            mediaChange = viewModelScope.launch {
                delay(3_000)
                rescan()
            }
        }
    }

    init {
        viewModelScope.launch { library.catalog.collect { c -> update { it.copy(catalog = c) } } }
        viewModelScope.launch { library.loading.collect { v -> update { it.copy(loading = v) } } }
        viewModelScope.launch { library.locales.collect { v -> update { it.copy(locales = v) } } }
        viewModelScope.launch { library.roots.collect { v -> update { it.copy(roots = v) } } }
        viewModelScope.launch { library.finished.collect { v -> update { it.copy(finished = v) } } }
        viewModelScope.launch { library.playedAt.collect { v -> update { it.copy(playedAt = v) } } }
        viewModelScope.launch { library.positions.collect { v -> update { it.copy(positions = v) } } }
        viewModelScope.launch { library.lastTrack.collect { v -> update { it.copy(lastTrack = v) } } }
        viewModelScope.launch { library.workLastTracks.collect { v -> update { it.copy(workLastTracks = v) } } }
        viewModelScope.launch { library.localFavorites.collect { v -> update { it.copy(localFavorites = v) } } }
        viewModelScope.launch {
            var previous: Settings? = null
            settingsRepo.settings.collect { new ->
                val old = previous
                previous = new
                update { it.copy(settings = new) }
                if (old == null) return@collect
                if (new.infoLocale != old.infoLocale) {
                    fetchJob?.cancel()
                    update { it.copy(fetching = false) }
                    launch {
                        rebuild().join()
                        fetchInfo()
                    }
                }
            }
        }
        runCatching {
            app.contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, mediaObserver)
        }
        settingsRepo.restorePlaybackBus()
        viewModelScope.launch { loadLibrary() }
    }

    override fun onCleared() {
        app.contentResolver.unregisterContentObserver(mediaObserver)
    }

    /** 短消息走 AppMessages 通道进官方 Snackbar 队列，不再占 UiState 单槽弹弹窗。 */
    private fun setMessage(value: String?) {
        value?.let { com.nlhaiuy.asplayer.core.AppMessages.show(it) }
    }

    private fun setMessage(value: String, retry: () -> Unit) {
        com.nlhaiuy.asplayer.core.AppMessages.show(
            value, app.getString(R.string.app_message_retry), retry,
        )
    }

    fun localeOf(code: String): String = library.localeOf(code, state.settings.infoLocale)

    fun workOf(uri: String): WorkItem? = state.catalog.workByTrack[uri]

    fun coverOf(uri: String): String? = state.catalog.trackCovers[uri] ?: library.coverOf(uri)

    fun work(key: String): WorkItem? = state.works.firstOrNull { it.key == key }

    fun setShelf(shelf: String) = update { it.copy(shelf = shelf) }

    fun clearHistory() = library.clearHistory()

    fun openWork(key: String) = update { it.copy(openWorks = it.openWorks - key + key) }

    /** 本地详情目的地移除后（onPop）才清打开记录，退场动画期间不提前动状态。 */
    fun closeWork(key: String) = update { it.copy(openWorks = it.openWorks - key) }

    fun toggleLocalFavorite(key: String) = library.toggleLocalFavorite(key)

    // ---- 设置事件（状态在 SettingsRepository，副作用在上面的订阅里） ----

    fun updateSettings(change: (Settings) -> Settings) = settingsRepo.update(change)

    fun updateDsp(change: (DspSettings) -> DspSettings) = settingsRepo.updateDsp(change)

    fun updateFloating(change: (FloatingConfig) -> FloatingConfig) = settingsRepo.updateFloating(change)

    fun audioCacheSize(context: android.content.Context): Long = audioCache.size(context)

    fun clearAudioCache(context: android.content.Context) = audioCache.clear(context)

    // ---- 加载、扫描与联网资料 ----

    /** 先读缓存让界面尽快可用，目录扫描等首屏完成后再做。 */
    private suspend fun loadLibrary() {
        val cached = withContext(Dispatchers.IO) { library.load() }
        rebuild().join()
        library.setLoading(false)
        playbackRepo.restoreQueue()
        if (cached.tracks.isNotEmpty()) delay(2_000)
        if (state.roots.isNotEmpty()) {
            rescan()
        } else {
            fetchInfo()
        }
    }

    /** 把本地文件、手动设置和联网资料合成界面数据。 */
    private fun rebuild(): Job {
        catalogJob?.cancel()
        val source = library.snapshot.value
        val default = state.settings.infoLocale
        val chosen = state.locales
        val job = viewModelScope.launch {
            val catalog = withContext(Dispatchers.IO) {
                library.buildCatalog(source, { chosen[it] ?: default })
            }
            update { it.copy(catalog = catalog) }
        }
        catalogJob = job
        return job
    }

    fun rescan() {
        if (scanJob?.isActive == true) {
            scanAgain = true
            return
        }
        scanJob = viewModelScope.launch {
            update { it.copy(scanning = true) }
            var scanOk = true
            try {
                do {
                    scanAgain = false
                    val target = state.roots
                    val previous = library.snapshot.value
                    val scan = withContext(Dispatchers.IO) { library.scan(target, previous) }
                    val result = scan.snapshot
                    if (target != state.roots) {
                        scanAgain = true
                        continue
                    }
                    // 只有文件夹读不了（权限被收回或路径失效）且一首没扫到才提示，
                    // 且不把空结果写进 Room 清空本地库；能读但没有音频就安静显示空状态。
                    val warning = scanWarningMessage(scan.problems, result.tracks.size)
                    if (warning != null) {
                        scanOk = false
                        setMessage(warning.joinToString("；") { app.text(it) }) { rescan() }
                        continue
                    }
                    if (result != library.snapshot.value) {
                        withContext(Dispatchers.IO) { library.save(result) }
                        rebuild().join()
                    }
                } while (scanAgain)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                scanOk = false
                setMessage(app.getString(R.string.library_view_model_warning_1, e.message ?: e.javaClass.simpleName)) { rescan() }
            } finally {
                update { it.copy(scanning = false) }
            }
            if (scanOk) lastScan = SystemClock.elapsedRealtime()
            playbackRepo.relocatePending()
            playbackRepo.restoreQueue()
            if (scanOk) fetchInfo()
        }
    }

    private fun fetchInfo() {
        if (fetchJob?.isActive == true) return
        fetchJob = viewModelScope.launch {
            val codes = state.works.mapNotNull { it.code }.distinct()
            // 批量判定（审计 19）：一次 IN 查询 + 一次目录列举，不逐 code 查库/stat
            val pending = withContext(Dispatchers.IO) {
                library.needsFetchAll(codes) { localeOf(it) }
            }
            if (pending.isEmpty()) return@launch
            update { it.copy(fetching = true) }
            var failures = 0
            var fetched = 0
            var lastRebuildAt = 0L
            for (code in pending) {
                when (withContext(Dispatchers.IO) { library.fetchInfo(code, localeOf(code)) }) {
                    WorkInfoRepository.Result.OK -> {
                        failures = 0
                        fetched++
                        // 重建节流合并（审计 19）：旧实现每获取 4 部全量 buildCatalog，
                        // 补全期 O(n²/4)；现在至多每 2 秒重建一次，结束再补一次终局重建。
                        // 首部获取立即重建（lastRebuildAt=0），新资料最迟 2 秒内上屏。
                        val now = SystemClock.elapsedRealtime()
                        if (shouldRebuildDuringFetch(lastRebuildAt, now)) {
                            lastRebuildAt = now
                            rebuild().join()
                        }
                    }
                    WorkInfoRepository.Result.NOT_FOUND -> failures = 0
                    // 连续失败多半是连不上，下次再试
                    WorkInfoRepository.Result.FAILED -> if (++failures >= 3) break
                }
                delay(300)
            }
            if (fetched > 0) rebuild()
            if (failures >= 3) setMessage(app.getString(R.string.library_view_model_now_1)) { fetchInfo() }
            update { it.copy(fetching = false) }
        }
    }

    fun refreshInfo(item: WorkItem) {
        val code = item.code ?: return
        val locale = localeOf(code)
        viewModelScope.launch {
            update { it.copy(fetching = true) }
            val result = withContext(Dispatchers.IO) {
                library.forgetInfo(code)
                library.fetchInfo(code, locale)
            }
            rebuild()
            update { it.copy(fetching = false) }
            when (result) {
                WorkInfoRepository.Result.OK -> Unit
                WorkInfoRepository.Result.NOT_FOUND ->
                    setMessage(app.getString(R.string.library_view_model_result_1, code))
                WorkInfoRepository.Result.FAILED ->
                    setMessage(app.getString(R.string.library_view_model_result_2)) { refreshInfo(item) }
            }
        }
    }

    /** 输入为空时解除绑定。 */
    fun bindCode(item: WorkItem, input: String) {
        val code = if (input.isBlank()) null else WorkCode.fromInput(input)
        if (input.isNotBlank() && code == null) {
            setMessage(app.getString(R.string.library_view_model_code_1))
            return
        }
        library.saveBoundCode(item.key, code)
        viewModelScope.launch {
            rebuild().join()
            work(item.key)?.let { if (code != null) refreshInfo(it) }
        }
    }

    fun setCover(item: WorkItem, uri: Uri?) {
        uri?.let(::persistRead)
        library.saveCustomCover(item.key, uri?.toString())
        rebuild()
    }

    private fun persistRead(uri: Uri) {
        runCatching {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    // ---- 根目录 ----

    fun addRoot(uri: Uri) {
        persistRead(uri)
        library.setRoots(state.roots + uri.toString())
        rescan()
    }

    var pickerDir: String?
        get() = library.pickerDir
        set(value) { library.pickerDir = value }

    var subtitlePickerDir: String?
        get() = library.subtitlePickerDir
        set(value) { library.subtitlePickerDir = value }

    /** 应用内选择器添加的目录。同一位置原先经系统选择器添加的记录会被它替换。 */
    fun addFolder(dir: File) {
        val path = dir.absolutePath
        fun inside(other: String) = other == path || other.startsWith("$path/")
        val replaced = state.roots.filter { root -> Storage.pathOf(root)?.let(::inside) == true }.toSet()
        val moved = library.snapshot.value.tracks.filter { !it.uri.startsWith("file:") }.mapNotNull { track ->
            val file = Storage.pathOf(track.uri)?.takeIf(::inside) ?: return@mapNotNull null
            track.uri to Uri.fromFile(File(file)).toString()
        }.toMap()
        library.migrate(moved)
        library.setRoots(state.roots - replaced + path)
        rescan()
    }

    fun removeRoot(root: String) {
        runCatching {
            app.contentResolver.releasePersistableUriPermission(Uri.parse(root), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        library.setRoots(state.roots - root)
        rescan()
    }

    suspend fun readText(uri: String): String? =
        withContext(Dispatchers.IO) { library.readText(uri) }

    /** 本地 pdf 备成本地文件给内置查看器。 */
    suspend fun pdfFile(uri: String): java.io.File? =
        withContext(Dispatchers.IO) { library.pdfFile(uri) }

    suspend fun header(uri: String): AudioHeader? =
        withContext(Dispatchers.IO) { library.header(uri) }

    // ---- 前后台 ----

    fun onForeground() {
        foreground = true
        // 首次扫描由启动流程负责
        if (lastScan > 0 &&
            SystemClock.elapsedRealtime() - lastScan > 30_000
        ) {
            rescan()
        }
    }

    fun onBackground() {
        foreground = false
    }

    companion object {
        /** 手动 DI 的 ViewModel factory（官方推荐的轻量方案）。 */
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                LibraryViewModel(
                    container.application,
                    container.library,
                    container.settings,
                    container.playback,
                    container.audioCache,
                )
            }
        }
    }
}
