package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.LocalNavAnimatedContentScope

private class Destination(val entry: NavEntry<NavKey>, val detail: Boolean, val player: Boolean)

/** 新栈是旧栈的真前缀即为返回（与 Navigation 3 的判定一致）。 */
internal fun isPop(old: List<Any>, new: List<Any>): Boolean =
    new.size < old.size && old.subList(0, new.size) == new

/**
 * 用 AnimatedContent 显示返回栈顶（ContainerTransformDemo 的结构）。
 * 进场页面画在退场页面之上，返回途中列表立即可点。
 * [entries] 与 [backStack] 一一对应；[instant] 为 true 时（同级分区切换）不做动画。
 */
@Composable
internal fun NavContent(backStack: List<NavKey>, entries: List<NavEntry<NavKey>>, instant: Boolean) {
    // 退场页面已不在栈里，要按内容标识留住它最后一次的条目供转场与退场组合用。
    // 组合体只做派生（当前栈条目 remember 建表），留存/清理在 SideEffect 里做：
    // 旧写法组合期写 map 且永不清理，条目随导航次数无限累积（审计 23）；
    // 推测性组合被丢弃时 SideEffect 不执行，留存状态不会被半成品污染。
    val current = remember(entries, backStack) {
        entries.mapIndexed { index, entry ->
            val key = backStack[index]
            entry.contentKey to Destination(
                entry,
                key is WorkKey || key is OnlineWorkKey || key is SiteWorkKey,
                key == NowPlayingKey,
            )
        }.toMap()
    }
    val retained = remember { mutableMapOf<Any, Destination>() }
    val composedKeys = remember { mutableSetOf<Any>() }
    val destinations = retained + current
    val keys = remember(current) { current.keys.toList() }
    // 上一份栈 keys 同样只在 SideEffect 里推进：pop 判定读推进前的值，
    // remember(keys) 保证同一份 keys 只判一次、推进后的重组不翻转结果
    val previousKeys = remember { mutableListOf<Any>() }
    val pop = remember(keys) { isPop(previousKeys, keys) }
    SideEffect {
        previousKeys.clear()
        previousKeys.addAll(keys)
        // 只留当前栈 + 仍在组合（含退场中）的条目，其余清掉
        retained.clear()
        retained.putAll(destinations.filterKeys { it in current || it in composedKeys })
    }
    AnimatedContent(
        targetState = keys.last(),
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            // 进详情看目标页，返回看离开的页
            val leaving = destinations.getValue(if (pop) initialState else targetState)
            when {
                instant -> ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
                leaving.detail -> detailTransform()
                pop && leaving.player -> playerPopTransform() using null
                else -> unifiedContentTransform(back = pop) using null
            }
        },
        label = "nav",
    ) { key ->
        // 登记正在组合的目的地（含退场页），SideEffect 清理时据此保留其条目
        DisposableEffect(key) {
            composedKeys.add(key)
            onDispose { composedKeys.remove(key) }
        }
        // 只把正在离开的页面降到 STARTED，它上面的点击检查随之失效；进场页面立即可操作
        val leaving = transition.targetState != EnterExitState.Visible
        val owner = rememberLifecycleOwner(maxLifecycle = if (leaving) Lifecycle.State.STARTED else Lifecycle.State.RESUMED)
        CompositionLocalProvider(
            LocalLifecycleOwner provides owner,
            LocalNavAnimatedContentScope provides this,
        ) {
            destinations.getValue(key).entry.Content()
        }
    }
}
