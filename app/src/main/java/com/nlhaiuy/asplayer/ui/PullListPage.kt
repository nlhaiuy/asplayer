package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 单列列表页（本地的曲目、声优、社团、标签共用）：下拉刷新的橡皮筋壳、
 * 下拉先展开折叠头、内容再短也能下拉（补白）、空状态占满整页。
 * 作品网格见 [WorksGrid]；这是它的单列列表版。
 *
 * @param emptyContent 非空表示列表是空的：显示它而不是 [content]
 */
@Composable
internal fun PullListPage(
    state: LazyListState,
    collapse: CollapsingHeaderState,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    emptyContent: (@Composable ColumnScope.() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    RubberBandPullToRefreshBox(refreshing, onRefresh, modifier.fillMaxSize()) { overscroll ->
        LazyColumn(
            Modifier.fillMaxSize().expandHeaderFirst(collapse, state),
            state = state,
            overscrollEffect = overscroll,
            contentPadding = rememberPullFillPadding(state, contentPadding),
        ) {
            if (emptyContent != null) emptyFillItem(state, emptyContent) else content()
        }
    }
}
