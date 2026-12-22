package com.nlhaiuy.asplayer

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.testing.asSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 黑白名单本地过滤的回归测试：规则变化会把同一份 PagingData 重新过滤后
 * 再次交给界面收集。cachedIn 在 combine 之后时底层 pageEventFlow 被
 * 收集第二次直接崩溃（真机 v2.0.783）；cachedIn 在前则可反复收集。
 */
class PagingFilterTest {

    private class FakeSource : PagingSource<Int, String>() {
        override fun getRefreshKey(state: PagingState<Int, String>): Int? = null

        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, String> =
            LoadResult.Page(
                data = listOf("a", "b", "c"),
                prevKey = null,
                nextKey = null,
            )
    }

    @Test
    fun rulesChangeRefiltersSamePagingDataWithoutDoubleCollect() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val rules = MutableStateFlow("" to "")
            val flow = Pager(PagingConfig(pageSize = 10, enablePlaceholders = false)) { FakeSource() }
                .flow
                .filterWithRules(rules, scope) { item, block, _ -> item != block }

            assertEquals(listOf("a", "b", "c"), flow.asSnapshot())

            // 规则变化：同一份 PagingData 重新过滤后再次收集，不崩溃且原地增减
            rules.value = "b" to ""
            assertEquals(listOf("a", "c"), flow.asSnapshot())

            rules.value = "" to ""
            assertEquals(listOf("a", "b", "c"), flow.asSnapshot())
        } finally {
            scope.cancel()
        }
    }
}
