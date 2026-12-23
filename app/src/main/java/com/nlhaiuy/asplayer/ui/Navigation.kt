package com.nlhaiuy.asplayer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.NavBackStack
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import androidx.navigation3.runtime.NavKey
import androidx.savedstate.serialization.SavedStateConfiguration
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import java.util.Locale
import kotlin.math.abs

/**
 * 预测返回进度诊断（测试版排查用）：把 NavigationEvent 手势的
 * progress/touchX/touchY/swipeEdge 采样写进调试日志，完成/取消时汇总
 * 事件数与最大进度。页面级返回（AppRoot）与模态底部表单（Sheet）各一份，
 * 对照两条路径系统给的进度。只记录、不改行为；调试日志关闭时零开销
 * （[DebugLog.log] 先判开关）。采样：首个事件必记，其后 progress 变化
 * ≥0.02 或 touchX 变化 ≥24px 才记，避免逐帧刷屏；进度恒 0 时只记首个
 * 事件与汇总，汇总里 maxProgress=0 即系统未给进度。
 */
internal class PredictiveBackLogger {
    private var active = false
    private var events = 0
    private var maxProgress = 0f
    private var lastLoggedProgress = -1f
    private var lastLoggedTouchX = Float.NaN

    /** 收到一个手势进度事件；返回是否实际采样记录（供单测）。 */
    fun onProgress(label: String, progress: Float, touchX: Float, touchY: Float, swipeEdge: Int): Boolean {
        if (!active) {
            active = true
            events = 0
            maxProgress = 0f
            lastLoggedProgress = -1f
            lastLoggedTouchX = Float.NaN
        }
        events++
        if (progress > maxProgress) maxProgress = progress
        val sampled = lastLoggedProgress < 0f ||
            abs(progress - lastLoggedProgress) >= 0.02f ||
            lastLoggedTouchX.isNaN() || abs(touchX - lastLoggedTouchX) >= 24f
        if (sampled) {
            lastLoggedProgress = progress
            lastLoggedTouchX = touchX
            DebugLog.log("back") {
                String.format(
                    Locale.US,
                    "%s 手势 progress=%.3f touchX=%.0f touchY=%.0f edge=%d",
                    label, progress, touchX, touchY, swipeEdge,
                )
            }
        }
        return sampled
    }

    /** 手势完成/取消（或按钮返回）汇总；无手势事件时也记一行区分。 */
    fun onFinished(label: String, completed: Boolean) {
        val result = if (completed) "完成" else "取消"
        if (active) {
            DebugLog.log("back") {
                String.format(
                    Locale.US,
                    "%s %s events=%d maxProgress=%.3f",
                    label, result, events, maxProgress,
                )
            }
        } else {
            DebugLog.log("back") { "$label $result（无手势进度事件）" }
        }
        active = false
        events = 0
        maxProgress = 0f
    }
}

/**
 * 页内回退（目录上级/歌词关闭等真覆盖层）用的返回拦截，仅确需拦截时才注册，
 * enabled=false 时不组合、不注册。页面级返回在 AppRoot 统一弹栈。
 * 四分区根部与小分区不拦截：系统返回直接退出。
 */
@Composable
internal fun Nav3Back(
    enabled: Boolean = true,
    onBack: () -> Unit,
) {
    if (!enabled) return
    val state = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = state,
        isBackEnabled = enabled,
        onBackCancelled = {},
        onBackCompleted = onBack,
    )
}

/**
 * 四分区模型：本地音声库、ASMRONE、JPASMR、ASMR18 是同级四分区，
 * 各自独立返回栈。分区内快捷小分区是页内状态，不进导航栈；
 * 搜索、详情、播放列表是分区内下钻目的地，压栈、逐层返回所属分区。
 * 四分区根部和小分区返回直接退出，不拦截、不回本地、不回默认小分区。
 */

/** 本地音声库分区根。 */
@Serializable
data object LibraryKey : NavKey

/** 本地搜索下钻目的地，自带搜索词；返回弹回上一层（根或作品页）。 */
@Serializable
data class LibrarySearchKey(val query: String) : NavKey

/** ASMRONE 分区根：发现/进度/列表/历史小分区是页内状态，不换目的地。 */
@Serializable
data object OnlineRootKey : NavKey

/** ASMRONE 搜索下钻目的地，自带搜索词；[id] 区分嵌套搜索各自的当前词。 */
@Serializable
data class OnlineSearchKey(val id: Long, val query: String) : NavKey

/** ASMRONE 某个播放列表下钻目的地，叠在全部列表（分区根的列表小分区）上。 */
@Serializable
data class OnlinePlaylistKey(val id: String, val label: String) : NavKey

/**
 * 旧版在线列表目的地（分区/搜索双重角色），仅为恢复旧保存状态保留：
 * 升级后进程恢复出旧栈时按字段映射渲染，不再新产生。
 */
@Serializable
data class OnlineKey(
    val source: String = "discover",
    val query: String = "",
    val progress: String = "marked",
    val search: Boolean = false,
) : NavKey

/** 网页站点分区根（JPASMR / ASMR18 各自底栈的根）。 */
@Serializable
data class SiteKey(val site: String) : NavKey

/**
 * 网页站点搜索下钻目的地，自带查询：[termPath] 非空是站内分类页（标签/社团/声优/系列/插画），
 * 否则是手动搜索词 [text]。[id] 区分嵌套搜索各自的列表状态。
 */
@Serializable
data class SiteSearchKey(
    val site: String,
    val id: Long,
    val text: String = "",
    val termPath: String? = null,
    val termLabel: String? = null,
) : NavKey

/** 全站搜索结果目的地：五在线站搜一个 RJ 号，按站分组；压当前栈，返回弹回原详情。 */
@Serializable
data class AllSitesSearchKey(val code: String) : NavKey

/** ASMRONE 作品详情目的地。 */
@Serializable
data class OnlineWorkKey(val id: Long) : NavKey

/** 网页站点作品详情目的地。 */
@Serializable
data class SiteWorkKey(val site: String, val postKey: String) : NavKey

@Serializable
data class WorkKey(val key: String) : NavKey

@Serializable
data object SettingsKey : NavKey

/** 设置二级页目的地（歌词与悬浮歌词 / 资料库 / 诊断），叠在设置一级页上，返回弹回一级页。 */
@Serializable
data class SettingsSectionKey(val section: String) : NavKey

@Serializable
data object PickerKey : NavKey

/** 正在播放全屏页目的地。 */
@Serializable
data object NowPlayingKey : NavKey

/**
 * 顶层导航的唯一入口（Navigation 3 教科书做法）：返回栈由界面层持有，
 * 各页面拿到 [Navigator] 后在导航事件发生处直接操作它；
 * ViewModel 只准备/加载数据，不持有导航状态或回调。
 * 四分区各自独立底栈（多返回栈），同级切换只换显示的栈、无转场，
 * 各栈与页面保存状态保留，切回不重载。
 */
class Navigator(
    private val stacks: Map<String, NavBackStack<NavKey>>,
    initialTop: String,
) {
    /** 当前分区（local / asmr / jp / a18）。 */
    var topLevel by mutableStateOf(initialTop)
        private set

    /**
     * 下一次场景切换无转场：同级四分区切换、从下钻页点快捷卡片回分区根时置位，
     * AppRoot 的 transitionSpec 据此返回无动画，切换完成后清除。
     * 详情/搜索等下钻进出不置位，保留缩放转场。
     */
    var instantTransition by mutableStateOf(false)
        private set

    fun clearInstantTransition() { instantTransition = false }

    private var nextSearchId = 1L

    /**
     * 分配搜索目的地 id（审计 15）：进程被杀恢复后，栈里已有搜索
     * 目的地的 id 必须续排——普通自增字段从 1 重来会与恢复出的
     * id 碰撞，contentKey 与筛选状态串扰。每次分配都扫全部栈的
     * 现有搜索 id 取最大值再加一（栈很小，开销可忽略），与恢复
     * 机制天然一致，不需要额外保存计数器。
     */
    private fun allocateSearchId(): Long {
        val existingMax = stacks.values.asSequence().flatten().mapNotNull { key ->
            when (key) {
                is OnlineSearchKey -> key.id
                is SiteSearchKey -> key.id
                else -> null
            }
        }.maxOrNull() ?: 0L
        val id = maxOf(nextSearchId, existingMax + 1)
        nextSearchId = id + 1
        return id
    }

    private val backStack: NavBackStack<NavKey> get() = stacks.getValue(topLevel)
    private fun stackOf(top: String) = stacks.getValue(top)

    val top: NavKey? get() = backStack.lastOrNull()

    /** 当前栈的快照，AppRoot 弹栈后据此同步清理 ViewModel 状态。 */
    val stack: List<NavKey> get() = backStack.toList()

    /** 当前栈是否只剩分区根：根部系统返回不拦截、直接退出。 */
    val atRoot: Boolean get() = backStack.size <= 1

    private fun logNav(action: String) =
        DebugLog.log("nav") { "$action 分区=$topLevel 栈=${backStack.map { describeKey(it) }}" }

    private fun NavBackStack<NavKey>.popKey(key: NavKey) { removeAll { it == key } }

    /** 设置一级页与二级页同属设置目的地，离开设置时一并弹掉，不留孤层。 */
    private fun NavBackStack<NavKey>.popSettings() {
        removeAll { it == SettingsKey || it is SettingsSectionKey }
    }
    private fun NavBackStack<NavKey>.pushKey(key: NavKey) { if (lastOrNull() != key) add(key) }

    /**
     * 同 key 去重压栈（审计 15，对照 openWork 先例）：栈里已有同一
     * 目的地时先移除旧层再压到栈顶，同一作品详情/列表/搜索结果
     * 不重复叠层，返回逐层弹回最近来处。已在栈顶时不动栈，
     * 不重启页面状态。搜索下钻（新 id）与设置一级/二级的层级
     * 关系不走这里。
     */
    private fun NavBackStack<NavKey>.pushUnique(key: NavKey) {
        if (lastOrNull() == key) return
        removeAll { it == key }
        add(key)
    }

    /**
     * 同级切换四分区：只换显示的底栈，其他栈原样保留，无转场，不产生返回历史。
     * 跨分区下钻（系列跳转等）不走这里：目的地压入当前历史栈，返回逐层弹回原详情。
     */
    fun showTop(top: String, instant: Boolean = true) {
        if (top !in stacks || top == topLevel) return
        if (instant) instantTransition = true
        topLevel = top
        logNav("showTop $top")
    }

    fun showLocal() = showTop("local")

    /** 兼容旧调用：切到 ASMRONE 分区。 */
    fun showOnline() = showTop("asmr")

    /**
     * 从下钻页（搜索/播放列表）点快捷卡片切小分区：弹回分区根再由界面切页内状态，
     * 同级切换无转场，不产生导航历史。
     */
    fun popToPartitionRoot(partition: String = topLevel) {
        val stack = stackOf(partition)
        if (stack.size > 1) {
            instantTransition = true
            while (stack.size > 1) stack.removeAt(stack.lastIndex)
        }
        showTop(partition)
        logNav("popToPartitionRoot $partition")
    }

    /** 弹掉当前栈顶，返回被弹掉的目的地（分区根不弹，系统返回直接退出）。 */
    fun popTop(): NavKey? {
        val popped = if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) else null
        logNav("返回 popTop=${describeKey(popped)}")
        return popped
    }

    fun openNowPlaying() { backStack.pushUnique(NowPlayingKey); logNav("openNowPlaying") }
    fun closeNowPlaying() { stacks.values.forEach { it.popKey(NowPlayingKey) }; logNav("closeNowPlaying") }

    fun openWork(key: String) {
        // 下钻压入当前历史栈：本地已拥有作品、正在播放页打开作品都回到来处，不切分区。
        backStack.popSettings(); backStack.popKey(PickerKey); backStack.popKey(NowPlayingKey)
        backStack.pushUnique(WorkKey(key))
        logNav("openWork")
    }

    fun closeWork() {
        // 作品详情可能在任一分区的历史栈里（跨分区下钻），只关当前栈里最近一层。
        val index = backStack.indexOfLast { it is WorkKey }
        if (index >= 0) backStack.removeAt(index)
        logNav("closeWork")
    }

    /** 本地搜索下钻：叠在当前层上，返回弹回上一层。 */
    fun openLibrarySearch(query: String) {
        backStack.pushUnique(LibrarySearchKey(query))
        logNav("openLibrarySearch")
    }

    /** ASMRONE 搜索下钻：自带搜索词，嵌套搜索各自独立，返回弹回上一层。 */
    fun pushOnlineSearch(query: String): OnlineSearchKey {
        // 跨分区详情（本地栈里的 ASMRONE 详情）点标签也压当前栈，返回弹回该详情。
        val key = OnlineSearchKey(allocateSearchId(), query)
        backStack.add(key)
        logNav("pushOnlineSearch")
        return key
    }

    /**
     * 详情页点标签叠加搜索的基准词：栈里最近一层搜索目的地的当前词优先，
     * 否则根部发现小分区的搜索词；不在发现小分区时为空（新搜索不带旧条件）。
     */
    fun onlineSearchBase(rootSource: String, rootQuery: String, currentQuery: (Long, String) -> String): String {
        val search = backStack.filterIsInstance<OnlineSearchKey>().lastOrNull()
        return when {
            search != null -> currentQuery(search.id, search.query)
            rootSource == "discover" -> rootQuery.trim()
            else -> ""
        }
    }

    /** 进入某个播放列表：下钻叠在全部列表上，返回弹回全部列表。 */
    fun pushOnlinePlaylist(id: String, label: String) {
        // 同一列表已在栈里（label 可能已改名）：以 id 为准去重，新 label 胜出
        if ((backStack.lastOrNull() as? OnlinePlaylistKey)?.id == id) {
            logNav("pushOnlinePlaylist")
            return
        }
        backStack.removeAll { it is OnlinePlaylistKey && it.id == id }
        backStack.add(OnlinePlaylistKey(id, label))
        logNav("pushOnlinePlaylist")
    }

    /** 全站搜索下钻：压当前历史栈，不切分区，返回弹回原详情。 */
    fun pushAllSitesSearch(code: String) {
        backStack.pushUnique(AllSitesSearchKey(code))
        logNav("pushAllSitesSearch")
    }

    fun openOnlineWork(id: Long) {
        // 系列跨分区、其他语言版本、正在播放页打开：都压当前历史栈，不切分区，
        // 返回逐层弹回原详情；同分区打开行为不变（当前栈即 ASMRONE 栈）。
        backStack.popSettings(); backStack.popKey(PickerKey); backStack.popKey(NowPlayingKey)
        backStack.pushUnique(OnlineWorkKey(id))
        logNav("openOnlineWork")
    }

    /** 网页站点搜索下钻：手动搜索词或分类页路径，返回弹回上一层（详情或分区根）。 */
    fun pushSiteSearch(site: String, text: String = "", termPath: String? = null, termLabel: String? = null): SiteSearchKey {
        // 跨分区站点详情点标签/系列也压当前栈，返回弹回该详情。
        val key = SiteSearchKey(site, allocateSearchId(), text, termPath, termLabel)
        backStack.add(key)
        logNav("pushSiteSearch $site")
        return key
    }

    fun openSiteWork(site: String, postKey: String) {
        backStack.popSettings(); backStack.popKey(PickerKey); backStack.popKey(NowPlayingKey)
        backStack.pushUnique(SiteWorkKey(site, postKey))
        logNav("openSiteWork $site")
    }

    /** 把本地作品栈设为 [keys]（只动本地栈）。 */
    fun setWorks(keys: List<String>) {
        val local = stackOf("local")
        val current = local.filterIsInstance<WorkKey>().map { it.key }
        if (current != keys) {
            local.removeAll { it is WorkKey || it == SettingsKey || it is SettingsSectionKey || it == PickerKey }
            local.addAll(keys.map(::WorkKey))
        }
        showTop("local", instant = false)
    }

    /** 打开设置一级页；[section] 非空时直达对应二级页（如崩溃日志提示深链诊断页）。 */
    fun openSettings(section: String? = null) {
        // 设置已在栈里（如崩溃提示在设置二级页上点开）：弹回一级页再按需进二级，
        // 不叠第二层设置、不留孤层二级页
        if (SettingsKey in backStack) {
            while (backStack.lastOrNull() != SettingsKey) {
                backStack.removeAt(backStack.lastIndex)
            }
        } else {
            backStack.add(SettingsKey)
        }
        if (section != null) backStack.pushKey(SettingsSectionKey(section))
        logNav("openSettings")
    }

    /** 设置一级页进二级页：压栈，系统返回弹回一级页。 */
    fun openSettingsSection(section: String) {
        backStack.pushKey(SettingsSectionKey(section))
        logNav("openSettingsSection $section")
    }

    fun closeSettings() { stacks.values.forEach { it.popSettings() }; logNav("closeSettings") }
    fun openPicker() { backStack.pushUnique(PickerKey); logNav("openPicker") }
    fun closePicker() { stacks.values.forEach { it.popKey(PickerKey) }; logNav("closePicker") }
}

/** 日志里的目的地简称；搜索词等内容不写进日志。 */
internal fun describeKey(key: NavKey?): String = when (key) {
    null -> "无"
    is OnlineKey -> "Online旧(source=${key.source},search=${key.search})"
    is OnlineSearchKey -> "OnlineSearch"
    is OnlinePlaylistKey -> "OnlinePlaylist"
    is OnlineWorkKey -> "OnlineWork(id=${key.id})"
    is SiteKey -> "Site(site=${key.site})"
    is SiteSearchKey -> "SiteSearch(site=${key.site})"
    is SiteWorkKey -> "SiteWork(site=${key.site})"
    is AllSitesSearchKey -> "AllSitesSearch"
    else -> key.javaClass.simpleName
}

/**
 * 返回栈保存/恢复的显式序列化配置：逐个注册全部目的地。
 * 不依赖反射（R8 混淆后反射找序列化器可能失败，进程被杀后恢复即闪退，
 * 清除应用数据才恢复正是这个症状）。
 */
val NavSavedStateConfiguration = SavedStateConfiguration {
    serializersModule = SerializersModule {
        polymorphic(NavKey::class) {
            subclass(LibraryKey::class, LibraryKey.serializer())
            subclass(LibrarySearchKey::class, LibrarySearchKey.serializer())
            subclass(OnlineRootKey::class, OnlineRootKey.serializer())
            subclass(OnlineSearchKey::class, OnlineSearchKey.serializer())
            subclass(OnlinePlaylistKey::class, OnlinePlaylistKey.serializer())
            subclass(OnlineKey::class, OnlineKey.serializer())
            subclass(SiteKey::class, SiteKey.serializer())
            subclass(SiteSearchKey::class, SiteSearchKey.serializer())
            subclass(OnlineWorkKey::class, OnlineWorkKey.serializer())
            subclass(SiteWorkKey::class, SiteWorkKey.serializer())
            subclass(AllSitesSearchKey::class, AllSitesSearchKey.serializer())
            subclass(WorkKey::class, WorkKey.serializer())
            subclass(SettingsKey::class, SettingsKey.serializer())
            subclass(SettingsSectionKey::class, SettingsSectionKey.serializer())
            subclass(PickerKey::class, PickerKey.serializer())
            subclass(NowPlayingKey::class, NowPlayingKey.serializer())
        }
    }
}
