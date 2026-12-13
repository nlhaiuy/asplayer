package com.nlhaiuy.asplayer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.NavBackStack
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import com.nlhaiuy.asplayer.diagnostics.UiRecorder
import androidx.navigation3.runtime.NavKey
import androidx.savedstate.serialization.SavedStateConfiguration
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass

/**
 * 页面级返回由 NavDisplay 直接接系统手势弹栈，progress 自动 seek
 * predictivePopTransitionSpec（轻划预览、松手取消弹回）。
 * 页内回退（搜索/分类/目录上级/歌词/栈底回首页）才用
 * NavigationBackHandler，且仅确需拦截时才注册：禁用状态的 handler
 * 仍留在 NavigationEventDispatcher 上会截断 NavDisplay 的手势进度
 * （日志实证：进度恒 0%、详情页不跟手、松手后才弹栈），
 * 所以 enabled=false 时直接不组合、不注册。
 */
@Composable
internal fun Nav3Back(
    name: String = "未命名",
    enabled: Boolean = true,
    onBack: () -> Unit,
) {
    // TEMP-DIAG（定位预测性返回不跟手，定位后删除）：记录每个页内 handler 的
    // 注册/未注册/注销时机。判读：详情页手势进行中若出现下层页面 handler
    // “注册”，就是手势中途注册截断了 NavDisplay 的 progress。
    DisposableEffect(name, enabled) {
        UiRecorder.record("TEMP-DIAG") { "handler $name ${if (enabled) "注册" else "未注册(enabled=false)"}" }
        onDispose { UiRecorder.record("TEMP-DIAG") { "handler $name 注销(enabled=$enabled)" } }
    }
    if (!enabled) return
    val state = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = state,
        isBackEnabled = enabled,
        onBackCancelled = { UiRecorder.record("TEMP-DIAG") { "handler $name onBackCancelled" } },
        onBackCompleted = {
            UiRecorder.record("TEMP-DIAG") { "handler $name onBackCompleted" }
            onBack()
        },
    )
}

/** Navigation 3 目的地。没有底栏：音声库是首页，其余页面叠在其上，返回就是逐层弹栈。 */
@Serializable
data object LibraryKey : NavKey

/** 本地搜索目的地，携带搜索词；从作品页点标签搜索时叠在作品页上，返回回到作品页。 */
@Serializable
data class LibrarySearchKey(val query: String) : NavKey

/**
 * 在线列表目的地：来源（发现/收藏/标记/历史/列表/某个目录）、搜索词等参数都在键里。
 * 点标签搜索时再叠一个搜索目的地，返回弹栈即恢复上一列表。
 */
@Serializable
data class OnlineKey(
    val source: String = "discover",
    val query: String = "",
    val progress: String = "marked",
    val search: Boolean = false,
) : NavKey

/** 网页站点列表目的地（japaneseasmr / asmr18.fans 各自底栈的根）。 */
@Serializable
data class SiteKey(val site: String) : NavKey

/** asmr.one 作品详情目的地。 */
@Serializable
data class OnlineWorkKey(val id: Long) : NavKey

/** 网页站点作品详情目的地。 */
@Serializable
data class SiteWorkKey(val site: String, val postKey: String) : NavKey

@Serializable
data class WorkKey(val key: String) : NavKey

@Serializable
data object SettingsKey : NavKey

@Serializable
data object PickerKey : NavKey

/** 正在播放全屏页目的地。 */
@Serializable
data object NowPlayingKey : NavKey

/**
 * 顶层导航的唯一入口（Navigation 3 教科书做法）：返回栈由界面层持有，
 * 各页面拿到 [Navigator] 后在导航事件发生处直接操作它；
 * ViewModel 只准备/加载数据，不持有导航状态或回调。
 * 本地/asmr.one/各站点各自独立底栈（多返回栈），切换顶层保留各栈状态。
 */
class Navigator(
    private val stacks: Map<String, NavBackStack<NavKey>>,
    initialTop: String,
) {
    /** 当前顶层（local / asmr / jp / a18）。多底栈：每顶层独立返回栈，切换只换显示的栈，
     *  各栈与页面保存状态都保留，切回不重载（Navigation 3 官方多返回栈模式）。 */
    var topLevel by mutableStateOf(initialTop)
        private set

    /** 顶层访问历史（最近访问在末尾、去重），仅记录切换顺序。 */
    private var topHistory by mutableStateOf(listOf(initialTop))

    /** 栈底系统返回的目标：官方多底栈规则，非首页栈底返回回首页（本地），
     *  不回上一个访问的站点（asmr 栈底返回跳 jp/a18 就是这个异常）；
     *  已在本地则 null，不拦截、按系统默认退出。 */
    val rootBackTarget: String? get() = if (topLevel == "local") null else "local"

    private val backStack: NavBackStack<NavKey> get() = stacks.getValue(topLevel)
    private fun stackOf(top: String) = stacks.getValue(top)

    val top: NavKey? get() = backStack.lastOrNull()

    /** 当前栈的快照，AppRoot 弹栈后据此同步清理 ViewModel 状态。 */
    val stack: List<NavKey> get() = backStack.toList()

    /** 当前栈是否只剩根目的地（栈底系统返回回上一顶层，没有上一顶层则退出）。 */
    val atRoot: Boolean get() = backStack.size <= 1

    private fun logNav(action: String) =
        DebugLog.log("nav") { "$action 顶层=$topLevel 栈=${backStack.map { describeKey(it) }}" }

    private fun NavBackStack<NavKey>.popKey(key: NavKey) { removeAll { it == key } }
    private fun NavBackStack<NavKey>.pushKey(key: NavKey) { if (lastOrNull() != key) add(key) }

    /** 切换顶层：只换显示的底栈，其他栈原样保留；记入顶层访问历史。 */
    fun showTop(top: String) {
        // 已在该顶层不重复触发（不打日志、不动状态）
        if (top !in stacks || top == topLevel) return
        topHistory = topHistory.filter { it != top } + top
        topLevel = top
        logNav("showTop $top")
    }

    /** 栈底系统返回：回首页本地（各站点底栈与页面状态原样保留），返回 "local"；
     *  已在本地返回 null 由系统退出。绝不回上一个站点。 */
    fun backToHome(): String? {
        val target = rootBackTarget ?: return null
        topHistory = listOf(target)
        topLevel = target
        logNav("backToHome $target")
        return target
    }

    fun showLocal() = showTop("local")

    /** 兼容旧调用：切到 asmr.one 顶层。站点切换请用 showTop(site)。 */
    fun showOnline() = showTop("asmr")

    /** 弹掉当前栈顶，返回被弹掉的目的地（栈底不弹）。 */
    fun popTop(): NavKey? {
        val popped = if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) else null
        logNav("返回 popTop=${describeKey(popped)}")
        return popped
    }

    fun openNowPlaying() { backStack.pushKey(NowPlayingKey); logNav("openNowPlaying") }
    fun closeNowPlaying() { stacks.values.forEach { it.popKey(NowPlayingKey) }; logNav("closeNowPlaying") }

    fun openWork(key: String) {
        val local = stackOf("local")
        local.popKey(SettingsKey); local.popKey(PickerKey); local.popKey(NowPlayingKey)
        local.removeAll { it is WorkKey && it.key == key }
        local.add(WorkKey(key))
        showTop("local")
    }

    fun closeWork() {
        val local = stackOf("local")
        val index = local.indexOfLast { it is WorkKey }
        if (index >= 0) local.removeAt(index)
        logNav("closeWork")
    }

    fun openLibrarySearch(query: String) { stackOf("local").pushKey(LibrarySearchKey(query)); showTop("local") }

    /** 切换 asmr.one 来源分区：清掉搜索/详情层，列表目的地换成新来源（只动 asmr 栈）。 */
    fun replaceOnline(key: OnlineKey) {
        val asmr = stackOf("asmr")
        // 已在同一目的地不重复换键，避免无谓的导航转场与页面重组
        if (topLevel == "asmr" && asmr.lastOrNull() == key) return
        asmr.removeAll { it is OnlineWorkKey || it == SettingsKey || it == PickerKey }
        // 分区切换回栈底单层：子层级（lists->playlist）与搜索层一并清掉，
        // 只换栈顶会留下 lists 在下面，返回又回到全部列表
        val index = asmr.indexOfFirst { it is OnlineKey }
        asmr.removeAll { it is OnlineKey }
        asmr.add(if (index >= 0) index else asmr.size, key)
        showTop("asmr")
    }

    /** 进入子层级在线列表（如全部列表 lists -> 某个播放列表 playlist）：叠在当前列表上，
     *  返回弹栈回上一层；不能用 replaceOnline 换掉 lists，否则栈底返回直接回音声库。 */
    fun pushOnline(key: OnlineKey) {
        stackOf("asmr").pushKey(key)
        showTop("asmr")
        logNav("pushOnline ${describeKey(key)}")
    }

    /** 从子层级在线列表回上一层（如 playlist -> lists）：栈里有上一层就弹栈；
     *  旧版本恢复出的单层栈没有上一层，退回换键到目标层。 */
    fun popOnlineTo(key: OnlineKey) {
        val asmr = stackOf("asmr")
        if (asmr.size > 1 && asmr[asmr.lastIndex - 1] == key) {
            popTop()
        } else {
            replaceOnline(key)
        }
    }

    fun pushOnlineSearch(query: String) {
        stackOf("asmr").pushKey(OnlineKey(query = query, search = true))
        showTop("asmr")
    }

    fun openOnlineWork(id: Long) {
        val asmr = stackOf("asmr")
        asmr.popKey(SettingsKey); asmr.popKey(PickerKey)
        asmr.add(OnlineWorkKey(id))
        showTop("asmr")
    }

    fun openSiteWork(site: String, postKey: String) {
        val stack = stackOf(site)
        stack.popKey(SettingsKey); stack.popKey(PickerKey)
        stack.add(SiteWorkKey(site, postKey))
        showTop(site)
    }

    /** 把本地作品栈设为 [keys]（只动本地栈）。 */
    fun setWorks(keys: List<String>) {
        val local = stackOf("local")
        val current = local.filterIsInstance<WorkKey>().map { it.key }
        if (current != keys) {
            local.removeAll { it is WorkKey || it == SettingsKey || it == PickerKey }
            local.addAll(keys.map(::WorkKey))
        }
        showTop("local")
    }

    fun openSettings() { backStack.pushKey(SettingsKey); logNav("openSettings") }
    fun closeSettings() { stacks.values.forEach { it.popKey(SettingsKey) }; logNav("closeSettings") }
    fun openPicker() { backStack.pushKey(PickerKey); logNav("openPicker") }
    fun closePicker() { stacks.values.forEach { it.popKey(PickerKey) }; logNav("closePicker") }
}

/** 日志里的目的地简称；搜索词等内容不写进日志。 */
internal fun describeKey(key: NavKey?): String = when (key) {
    null -> "无"
    is OnlineKey -> "Online(source=${key.source},search=${key.search})"
    is OnlineWorkKey -> "OnlineWork(id=${key.id})"
    is SiteKey -> "Site(site=${key.site})"
    is SiteWorkKey -> "SiteWork(site=${key.site})"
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
            subclass(OnlineKey::class, OnlineKey.serializer())
            subclass(SiteKey::class, SiteKey.serializer())
            subclass(OnlineWorkKey::class, OnlineWorkKey.serializer())
            subclass(SiteWorkKey::class, SiteWorkKey.serializer())
            subclass(WorkKey::class, WorkKey.serializer())
            subclass(SettingsKey::class, SettingsKey.serializer())
            subclass(PickerKey::class, PickerKey.serializer())
            subclass(NowPlayingKey::class, NowPlayingKey.serializer())
        }
    }
}
