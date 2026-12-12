package com.nlhaiuy.asplayer.ui

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.savedstate.serialization.SavedStateConfiguration
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass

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
 * 音声库常驻栈底，保住列表滚动位置；栈里多于一层时 NavDisplay 接管系统返回。
 */
class Navigator(private val backStack: NavBackStack<NavKey>) {
    val top: NavKey? get() = backStack.lastOrNull()

    /** 栈的快照，AppRoot 弹栈后据此同步清理 ViewModel 状态。 */
    val stack: List<NavKey> get() = backStack.toList()

    private fun pop(key: NavKey) { backStack.removeAll { it == key } }
    private fun push(key: NavKey) { if (backStack.lastOrNull() != key) backStack.add(key) }

    /** 弹掉栈顶，返回被弹掉的目的地（栈底不弹）。 */
    fun popTop(): NavKey? =
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) else null

    fun openNowPlaying() = push(NowPlayingKey)
    fun closeNowPlaying() = pop(NowPlayingKey)

    fun openWork(key: String) {
        pop(SettingsKey); pop(PickerKey); pop(NowPlayingKey)
        backStack.removeAll { it is WorkKey && it.key == key }
        backStack.add(WorkKey(key))
    }

    fun closeWork() {
        val index = backStack.indexOfLast { it is WorkKey }
        if (index >= 0) backStack.removeAt(index)
    }

    fun openLibrarySearch(query: String) = push(LibrarySearchKey(query))

    /** 进入在线列表：栈上还没有在线目的地时叠一个，已有则不动（详情/搜索层保留）。 */
    fun showOnline() {
        pop(SettingsKey); pop(PickerKey); pop(NowPlayingKey)
        if (backStack.none { it is OnlineKey }) backStack.add(OnlineKey())
    }

    /** 回到本地：揭掉全部在线层（列表、搜索、详情）与设置/选择层。 */
    fun showLocal() {
        backStack.removeAll {
            it is OnlineKey || it is OnlineWorkKey || it is SiteWorkKey || it == SettingsKey || it == PickerKey
        }
    }

    /** 切换在线来源分区：清掉搜索/详情层，列表目的地换成新来源。 */
    fun replaceOnline(key: OnlineKey) {
        backStack.removeAll { it is OnlineWorkKey || it is SiteWorkKey || it == SettingsKey || it == PickerKey }
        val index = backStack.indexOfLast { it is OnlineKey }
        if (index >= 0) {
            // 搜索目的地叠在列表上时一并清掉，只留换好的列表层
            while (backStack.size > index + 1) backStack.removeAt(backStack.lastIndex)
            backStack[index] = key
            // 若下面还有更早的在线列表层（系列跳转叠的），保留不动
        } else {
            backStack.add(key)
        }
    }

    fun pushOnlineSearch(query: String) = push(OnlineKey(query = query, search = true))

    fun openOnlineWork(id: Long) {
        pop(SettingsKey); pop(PickerKey)
        backStack.add(OnlineWorkKey(id))
    }

    fun openSiteWork(site: String, postKey: String) {
        pop(SettingsKey); pop(PickerKey)
        backStack.add(SiteWorkKey(site, postKey))
    }

    /**
     * 把作品栈设为 [keys]。与当前作品栈相同时不动作品页条目，只揭掉在线/设置/选择层，
     * 下层作品页的滚动等保存状态不会被重置。
     */
    fun setWorks(keys: List<String>) {
        val current = backStack.filterIsInstance<WorkKey>().map { it.key }
        if (current == keys) {
            showLocal()
            return
        }
        backStack.removeAll {
            it is WorkKey || it is OnlineKey || it is OnlineWorkKey || it is SiteWorkKey ||
                it == SettingsKey || it == PickerKey
        }
        backStack.addAll(keys.map(::WorkKey))
    }

    fun openSettings() = push(SettingsKey)
    fun closeSettings() = pop(SettingsKey)
    fun openPicker() = push(PickerKey)
    fun closePicker() = pop(PickerKey)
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
            subclass(OnlineWorkKey::class, OnlineWorkKey.serializer())
            subclass(SiteWorkKey::class, SiteWorkKey.serializer())
            subclass(WorkKey::class, WorkKey.serializer())
            subclass(SettingsKey::class, SettingsKey.serializer())
            subclass(PickerKey::class, PickerKey.serializer())
            subclass(NowPlayingKey::class, NowPlayingKey.serializer())
        }
    }
}
