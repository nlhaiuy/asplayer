package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
    // 退场页面已不在栈里，按内容标识记住它最后一次的条目
    val destinations = remember { mutableMapOf<Any, Destination>() }
    entries.forEachIndexed { index, entry ->
        val key = backStack[index]
        destinations[entry.contentKey] = Destination(
            entry,
            key is WorkKey || key is OnlineWorkKey || key is SiteWorkKey,
            key == NowPlayingKey,
        )
    }
    val keys = entries.map { it.contentKey }
    val previous = remember { mutableListOf<Any>() }
    val pop = remember(keys) {
        isPop(previous, keys).also {
            previous.clear()
            previous.addAll(keys)
        }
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
