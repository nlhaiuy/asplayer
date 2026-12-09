package com.nlhaiuy.asplayer.data

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.SiteQuery
import com.nlhaiuy.asplayer.core.SiteTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 一个网页站点的浏览状态：列表、分栏、搜索、打开的作品。滚动状态放在这里，离开页面再回来位置还在。 */
class SiteBrowse(val site: Site, private val scope: CoroutineScope) {
    val items = mutableStateListOf<SitePost>()
    val grid = LazyGridState()

    var query by mutableStateOf<SiteQuery>(SiteQuery.Home)
        private set
    var tab by mutableStateOf(site.tabs.first())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** 非空表示被 Cloudflare 拦住，需要在可见的浏览器里通过验证；值是要打开的地址。 */
    var challenge by mutableStateOf<String?>(null)
        private set

    private var page = 0
    var hasNext by mutableStateOf(true)
        private set
    private var job: Job? = null

    /** 当前打开的作品：先用列表里的信息撑起页面，详情加载好再补全。 */
    var post by mutableStateOf<SitePost?>(null)
        private set
    var detail by mutableStateOf<SiteDetail?>(null)
        private set
    var detailError by mutableStateOf<String?>(null)
        private set
    private var detailJob: Job? = null

    /** 换查询或分栏，从第一页重新开始，并回到列表。 */
    fun show(query: SiteQuery = this.query, tab: SiteTab = this.tab) {
        job?.cancel()
        this.query = query
        this.tab = tab
        post = null
        items.clear()
        page = 0
        hasNext = true
        loading = false
        error = null
        challenge = null
        scope.launch { grid.scrollToItem(0) }
        more()
    }

    fun more() {
        if (job?.isActive == true || !hasNext) return
        val next = page + 1
        job = scope.launch {
            loading = true
            error = null
            challenge = null
            try {
                val result = site.list(query, tab, next)
                val known = items.map { it.key }.toSet()
                items += result.items.filter { it.key !in known }
                page = next
                hasNext = result.hasNext
            } catch (e: CancellationException) {
                throw e
            } catch (e: JapaneseChallenge) {
                challenge = e.url
            } catch (e: Exception) {
                error = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }

    fun open(p: SitePost) {
        post = p
        loadDetail(p)
    }

    fun reloadDetail() {
        post?.let { loadDetail(it) }
    }

    private fun loadDetail(p: SitePost) {
        detailJob?.cancel()
        detail = null
        detailError = null
        challenge = null
        detailJob = scope.launch {
            try {
                val d = site.detail(p)
                if (d == null) detailError = "网站上没有这部作品" else detail = d
            } catch (e: CancellationException) {
                throw e
            } catch (e: JapaneseChallenge) {
                challenge = e.url
            } catch (e: Exception) {
                detailError = e.message ?: "加载失败"
            }
        }
    }

    fun close() {
        detailJob?.cancel()
        post = null
        detail = null
        detailError = null
    }

    /** 验证通过后：重新加载当前页或作品。 */
    fun retryAfterChallenge() {
        challenge = null
        if (post != null) reloadDetail() else more()
    }
}
