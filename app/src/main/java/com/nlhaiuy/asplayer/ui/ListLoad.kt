package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 列表此刻的加载类型：同一时刻最多一种，每种只对应一个指示器，互不重叠。
 *
 * - [Initial]：首次加载，还没有任何内容 → 整页居中一个 [AppLoadingIndicator]
 * - [Refresh]：从头重新加载（下拉刷新、重试、切换排序等）→ 只有列表顶部的下拉刷新指示器
 * - [Append]：滚到底部加载更多 → 只有列表底部一行的 [AppLoadingIndicator]
 *
 * 顶栏右上角的转圈只表示列表之外的后台任务（如本地获取作品资料），不属于列表加载。
 */
internal enum class ListLoad { None, Initial, Refresh, Append }

/**
 * 由列表当前的状态算出 [ListLoad]。
 *
 * @param hasItems 列表里已经有内容
 * @param replacing 正在从头加载（首次加载或刷新）：会替换/重建列表
 * @param appending 正在加载下一页
 * @param userPulled 这次从头加载是用户下拉触发的：即使列表是空的，也属于刷新而不是首次加载
 */
internal fun listLoadOf(hasItems: Boolean, replacing: Boolean, appending: Boolean, userPulled: Boolean): ListLoad = when {
    replacing && !hasItems && !userPulled -> ListLoad.Initial
    replacing -> ListLoad.Refresh
    appending -> ListLoad.Append
    else -> ListLoad.None
}

/**
 * 全应用统一的加载指示器：与下拉刷新同款（Material 3 Expressive 的带容器加载指示器，
 * 容器 primaryContainer、中心 onPrimaryContainer）。首次加载、追加加载、顶栏后台任务、
 * 更新横幅都用它。[progress] 非空为确定进度（0..1），为空为不定进度。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AppLoadingIndicator(
    modifier: Modifier = Modifier.size(LoadingIndicatorDefaults.ContainerWidth, LoadingIndicatorDefaults.ContainerHeight),
    progress: (() -> Float)? = null,
) {
    if (progress == null) {
        ContainedLoadingIndicator(
            modifier = modifier,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            indicatorColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    } else {
        ContainedLoadingIndicator(
            progress = progress,
            modifier = modifier,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            indicatorColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}
