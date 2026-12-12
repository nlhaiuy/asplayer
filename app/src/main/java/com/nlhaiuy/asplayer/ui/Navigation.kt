package com.nlhaiuy.asplayer.ui

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Navigation 3 目的地。没有底栏：音声库是首页，其余页面叠在其上。 */
@Serializable
internal data object LibraryKey : NavKey

@Serializable
internal data object OnlineKey : NavKey

@Serializable
internal data class WorkKey(val key: String) : NavKey

@Serializable
internal data object SettingsKey : NavKey

@Serializable
internal data object PickerKey : NavKey

/**
 * 顶层导航的唯一入口（Navigation 3 教科书做法）：返回栈由界面层持有，
 * 各页面拿到 [Navigator] 后在导航事件发生处直接操作它；
 * ViewModel 只准备状态（选站点、打开作品、恢复系列位置），不持有导航回调。
 * 音声库常驻栈底，保住列表滚动位置；栈里多于一层时 NavDisplay 接管系统返回。
 */
internal class Navigator(private val backStack: NavBackStack<NavKey>) {
    val top: NavKey? get() = backStack.lastOrNull()

    private fun pop(key: NavKey) { backStack.removeAll { it == key } }
    private fun push(key: NavKey) { if (backStack.lastOrNull() != key) backStack.add(key) }

    fun openWork(key: String) {
        pop(SettingsKey); pop(PickerKey)
        backStack.removeAll { it is WorkKey && it.key == key }
        backStack.add(WorkKey(key))
    }

    fun closeWork() {
        val index = backStack.indexOfLast { it is WorkKey }
        if (index >= 0) backStack.removeAt(index)
    }

    fun showOnline() {
        pop(SettingsKey); pop(PickerKey)
        if (OnlineKey !in backStack) backStack.add(OnlineKey)
    }

    fun showLocal() {
        pop(OnlineKey); pop(SettingsKey); pop(PickerKey)
    }

    /**
     * 把作品栈设为 [keys]（本地搜索、搜索返回、系列跳转恢复）。
     * 与当前作品栈相同时不动作品页条目，只揭掉在线/设置/选择层，
     * 这样系列恢复时下层作品页的滚动等保存状态不会被重置。
     */
    fun setWorks(keys: List<String>) {
        val current = backStack.filterIsInstance<WorkKey>().map { it.key }
        if (current == keys) {
            pop(OnlineKey); pop(SettingsKey); pop(PickerKey)
            return
        }
        backStack.removeAll { it is WorkKey || it == OnlineKey || it == SettingsKey || it == PickerKey }
        backStack.addAll(keys.map(::WorkKey))
    }

    fun openSettings() = push(SettingsKey)
    fun closeSettings() = pop(SettingsKey)
    fun openPicker() = push(PickerKey)
    fun closePicker() = pop(PickerKey)
}
