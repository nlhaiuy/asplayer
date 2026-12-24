package com.nlhaiuy.asplayer.ui

import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.res.painterResource
import com.nlhaiuy.asplayer.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.OnlineViewModel
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.core.WorkCode
import com.nlhaiuy.asplayer.data.AllSiteResult
import com.nlhaiuy.asplayer.data.SeriesFailKind
import com.nlhaiuy.asplayer.data.SeriesHit
import kotlinx.coroutines.Job
import androidx.compose.ui.res.stringResource

/**
 * 全站搜索汇总行文案（纯函数，单测覆盖）：找到的站不置顶、站序固定，结果到达不重排跳动，
 * 收录情况靠这一行汇总。无网络时注明下面是缓存/已保存结果。
 */
internal fun allSitesSummary(
    foundSites: Int,
    unsureSites: Int,
    searchingSites: Int,
    totalSites: Int,
    offline: Boolean,
    hasCached: Boolean,
): com.nlhaiuy.asplayer.core.UiText = when {
    offline && foundSites == 0 && unsureSites == 0 && searchingSites == totalSites ->
        com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_1)
    offline -> com.nlhaiuy.asplayer.core.UiText.Join(buildList {
        add(com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_2))
        add(if (hasCached) com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_3) else com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_4))
        add(com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_5, listOf(foundSites)))
        if (unsureSites > 0) add(com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_6, listOf(unsureSites)))
    })
    searchingSites > 0 ->
        if (foundSites > 0) com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_7, listOf(foundSites)) else com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_8)
    unsureSites > 0 -> com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_9, listOf(foundSites, unsureSites))
    foundSites == 0 -> com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_10, listOf(totalSites))
    else -> com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_11, listOf(foundSites))
}

/** 没查准原因文案，与系列弹窗的失败分级（超时/网络/HTTP/解析）同一套。 */
internal fun allSiteUnsureText(kind: SeriesFailKind): com.nlhaiuy.asplayer.core.UiText = when (kind) {
    SeriesFailKind.TIMEOUT -> com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_site_unsure_text_1)
    SeriesFailKind.NETWORK -> com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_site_unsure_text_2)
    SeriesFailKind.HTTP -> com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_site_unsure_text_3)
    SeriesFailKind.PARSE -> com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_site_unsure_text_4)
}

/**
 * 全站搜索结果页：五在线站搜一个 RJ 号（不查本地音声库），按固定站序分组。
 * 进页先预填系列缓存与上次每站结果、只现查没查准/未知站（数据层双向复用）；
 * 收录的站显示统一作品卡片（同站多命中全显示、两列），点进该站详情
 * （压当前栈，返回弹回本页）；无结果与未查准视觉区分，未查准点名原因可单站重试。
 * 全部重试只查未查准/未知站；下拉刷新强制五站全查。离开页面取消本页会话，
 * 不误取消与系列查询共享的在查任务。
 */
@Composable
internal fun AllSitesSearchScreen(online: OnlineViewModel, navigator: Navigator, code: String) {
    val sites = listOf("asmr", "jp", "a18", "jasmr", "emoe")
    // siteKey -> 结果；不在表里是还没查到（搜索中或无网络未查询）
    val results = remember(code) { mutableStateMapOf<String, AllSiteResult>() }
    var searching by remember(code) { mutableStateOf(sites.toSet()) }
    var offline by remember(code) { mutableStateOf(false) }
    var pullRefreshing by remember(code) { mutableStateOf(false) }
    var session by remember(code) { mutableStateOf<Job?>(null) }
    val onlineState by online.uiState.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current

    fun start(forceAll: Boolean = false, onlyKeys: Set<String>? = null) {
        session?.cancel()
        offline = false
        searching = when {
            onlyKeys != null -> onlyKeys
            forceAll -> sites.toSet()
            else -> sites.filter { results[it] == null || results[it]?.unsure == true }.toSet()
                .ifEmpty { sites.toSet() }
        }
        session = online.searchAllSites(code, forceAll = forceAll, onlyKeys = onlyKeys) { update ->
            update.result?.let { result ->
                results[result.siteKey] = result
                searching = searching - result.siteKey
            }
            if (update.offline) offline = true
            if (update.done) {
                searching = emptySet()
                pullRefreshing = false
            }
        }
    }

    // 同步触发搜索（数据层自起协程）：keyed SideEffect，不为它分配协程（审计 11）
    SideEffect(code) { start() }
    // 离开页面取消本页会话（停回调）；共享查询任务在数据层继续，不误取消。
    // 捕获本轮 session 再取消：SideEffect 先于 DisposableEffect 执行，
    // code 变化时 start() 已换新 session，读最新值会误取消新会话
    DisposableEffect(code) {
        val current = session
        onDispose { current?.cancel() }
    }

    val foundSites = results.values.count { it.hits.isNotEmpty() }
    val unsureSites = results.values.count { it.unsure }
    val retryKeys = sites.filter { results[it] == null || results[it]?.unsure == true }.toSet()
    val done = searching.isEmpty()

    Page(
        title = stringResource(R.string.all_sites_search_done_1, code),
        onBack = { navigator.popTop() },
        // 下拉刷新语义：强制五站全查（绕过缓存预填）；全部重试只查未查准/未知站
        onRefresh = {
            pullRefreshing = true
            start(forceAll = true)
        },
        refreshing = pullRefreshing,
    ) {
        item(key = "summary", contentType = "all-sites-summary") {
            Column(Modifier.fillMaxWidth().animateItem().padding(top = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (offline) {
                        Icon(
                            painterResource(R.drawable.ic_cloud_off_rounded_fill0), null,
                            Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.size(6.dp))
                    }
                    Text(
                        allSitesSummary(
                            foundSites = foundSites,
                            unsureSites = unsureSites,
                            searchingSites = if (offline) retryKeys.size else searching.size,
                            totalSites = sites.size,
                            offline = offline,
                            hasCached = results.values.any { it.fromCache },
                        ).text(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (offline) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (done && (offline || retryKeys.isNotEmpty() || foundSites == 0)) {
                    Row {
                        if (retryKeys.isNotEmpty()) {
                            // 无网络时重试走同一入口：有未定案站只查它们，全定案则强制全查
                            TextButton(onClick = {
                                if (offline && retryKeys.isEmpty()) start(forceAll = true)
                                else start(onlyKeys = retryKeys)
                            }, shapes = ButtonDefaults.shapes()) { Text(if (offline) stringResource(R.string.common_retry) else stringResource(R.string.all_sites_search_done_2)) }
                        } else if (offline) {
                            TextButton(onClick = { start(forceAll = true) }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.common_retry)) }
                        }
                        if (foundSites == 0) {
                            TextButton(onClick = {
                                runCatching { uriHandler.openUri(WorkCode.pageUrl(code)) }
                            }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.common_open_dlsite)) }
                        }
                    }
                }
            }
        }
        sites.forEach { siteKey ->
            item(key = siteKey, contentType = "all-sites-site") {
                Column(Modifier.fillMaxWidth().animateItem()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle(PartitionNames.label(siteKey) ?: siteKey)
                        val result = results[siteKey]
                        if (result?.fromCache == true) {
                            Text(
                                stringResource(R.string.all_sites_search_result_1),
                                Modifier.padding(start = 6.dp, top = 16.dp, bottom = 8.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (siteKey in searching && result != null) {
                            AppLoadingIndicator(
                                Modifier.padding(start = 8.dp, top = 16.dp, bottom = 8.dp).size(14.dp),
                            )
                        }
                    }
                    val result = results[siteKey]
                    when {
                        result == null && siteKey in searching -> Row(
                            Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppLoadingIndicator(Modifier.size(18.dp))
                            Text(
                                stringResource(R.string.all_sites_search_all_sites_summary_8),
                                Modifier.padding(start = 10.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        result == null -> Row(
                            Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_cloud_off_rounded_fill0), null,
                                Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                stringResource(R.string.all_sites_search_result_2),
                                Modifier.padding(start = 6.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        result.unsure -> Row(
                            Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_error_rounded_fill0), null,
                                Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                allSiteUnsureText(result.unsureKind ?: SeriesFailKind.PARSE).text(),
                                Modifier.padding(start = 6.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                            TextButton(
                                onClick = { start(onlyKeys = setOf(siteKey)) },
                                shapes = ButtonDefaults.shapes(),
                                enabled = siteKey !in searching,
                            ) { Text(stringResource(R.string.common_retry)) }
                        }
                        result.hits.isEmpty() -> Row(
                            Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_search_off_rounded_fill0), null,
                                Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                stringResource(R.string.all_sites_search_result_3),
                                Modifier.padding(start = 6.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        else -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            // 同站多命中全显示：两列、列距 12dp/行距 16dp，与列表页网格同一规格
                            result.hits.chunked(2).forEach { rowHits ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    rowHits.forEach { hit ->
                                        AllSiteHitCard(
                                            online = online,
                                            navigator = navigator,
                                            code = code,
                                            hit = hit,
                                            account = onlineState.account,
                                            // 进度父级已 collect 整份状态，算好传入：
                                            // 逐卡不再各 collect 一份全量 uiState（审计 19）
                                            progress = hit.work?.let {
                                                onlineState.marksByWork[it.id]?.progress ?: it.progress
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (rowHits.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 全站搜索的一张命中卡：统一 [WorkCardModel]（年龄/字幕/来源标、RJ 标 8dp 边距、
 * coverKey 与列表卡同规则共享飞行，修饰符常驻、只切 isEnabled，见 SharedCover）。
 * 长按菜单与各站列表卡一致（收藏/浏览器/DLsite 按站适用，想听只 ASMRONE/EMOE）；
 * 唯独不放「全站搜索」——已经在本页搜这个号，再压一层同页没有意义。
 */
@Composable
private fun AllSiteHitCard(
    online: OnlineViewModel,
    navigator: Navigator,
    code: String,
    hit: SeriesHit,
    account: String?,
    progress: String?,
    modifier: Modifier = Modifier,
) {
    val uriHandler = LocalUriHandler.current
    val work = hit.work
    val post = hit.post
    var cardMenu by remember(hit.siteKey, work?.id, post?.key) { mutableStateOf(false) }
    var accountSheet by remember(hit.siteKey, work?.id, post?.key) { mutableStateOf(false) }
    // 进度由父级从标记单一数据源算好传入（同列表卡），不本地记覆盖
    val browse = online.browse(hit.siteKey)

    Box(modifier) {
        WorkCard(
            WorkCardModel(
                coverKey = work?.let { onlineCoverKey(it.id) }
                    ?: post?.let { siteCoverKey(hit.siteKey, it.key) }
                    ?: "cover_${hit.siteKey}_$code",
                cover = work?.let { online.cover(it.id) } ?: post?.cover,
                coverFallbacks = post?.coverFallbacks.orEmpty(),
                title = when {
                    work != null -> work.title
                    post != null && browse?.chineseTitle == true -> post.titleAlt ?: post.title
                    else -> post?.title.orEmpty()
                },
                subtitle = work?.circle.orEmpty()
                    .ifEmpty { post?.circle ?: post?.date.orEmpty() },
                trailingSubtitle = work?.voices?.joinToString("、")
                    ?.takeIf { it.isNotEmpty() } ?: post?.cv,
                ageTag = work?.ageLabel ?: com.nlhaiuy.asplayer.core.UiText.Res(R.string.age_r18).takeIf { post?.adult == true },
                hasSubtitle = work?.hasSubtitle ?: post?.hasSubtitle ?: false,
                code = work?.code ?: post?.code ?: code,
                sourceTag = post?.source?.let { com.nlhaiuy.asplayer.core.UiText.Raw(it) },
                // 全站搜索无列表排序条件，不显示封面指标（metric 恒 null）
                onLongClick = { cardMenu = true },
                onClick = {
                    when {
                        work != null -> {
                            online.openOnlineWork(work)
                            navigator.openOnlineWork(work.id)
                        }
                        post != null -> {
                            browse?.open(post)
                            navigator.openSiteWork(hit.siteKey, post.key)
                        }
                    }
                },
            ),
        )
        AppDropdownMenu(cardMenu, { cardMenu = false }) {
            if (work != null) {
                AppMenuItem(
                    if (progress == "marked") stringResource(R.string.all_sites_search_progress_1) else stringResource(R.string.progress_marked),
                    {
                        cardMenu = false
                        if (account == null) accountSheet = true else {
                            val next = if (progress == "marked") null else "marked"
                            online.setProgress(work, next)
                        }
                    },
                    icon = R.drawable.ic_headphones_rounded_fill1,
                )
                AppMenuItem(
                    stringResource(R.string.all_sites_search_next_1, PartitionNames.ASMR),
                    { cardMenu = false; runCatching { uriHandler.openUri(ASMR_SITE + work.code) } },
                    icon = R.drawable.ic_public_rounded_fill0,
                )
                AppMenuItem(
                    stringResource(R.string.common_open_dlsite),
                    { cardMenu = false; runCatching { uriHandler.openUri(WorkCode.pageUrl(work.code)) } },
                    icon = R.drawable.ic_public_rounded_fill0,
                )
            } else if (post != null && browse != null) {
                // EMOE 不要收藏（进度够用），与 EMOE 列表卡一致不放收藏项
                if (hit.siteKey != "emoe") AppMenuItem(
                    if (browse.isFavorite(post)) stringResource(R.string.playback_service_lyrics_enabled_1) else stringResource(R.string.playback_service_lyrics_enabled_2),
                    { cardMenu = false; browse.toggleFavorite(post) },
                    icon = if (browse.isFavorite(post)) R.drawable.ic_favorite_rounded_fill1
                    else R.drawable.ic_favorite_rounded_fill0,
                )
                // 进度只 EMOE 保留，JPASMR/ASMR18/JASMR 不用进度
                if (hit.siteKey == "emoe") {
                    val prog = browse.progressOf(post)
                    AppMenuItem(
                        if (prog == "marked") stringResource(R.string.all_sites_search_progress_1) else stringResource(R.string.progress_marked),
                        {
                            cardMenu = false
                            browse.setProgress(post, if (prog == "marked") null else "marked")
                        },
                        icon = R.drawable.ic_headphones_rounded_fill1,
                    )
                }
                (post.code ?: code).let { postCode ->
                    AppMenuItem(
                        stringResource(R.string.common_open_dlsite),
                        { cardMenu = false; runCatching { uriHandler.openUri(WorkCode.pageUrl(postCode)) } },
                        icon = R.drawable.ic_public_rounded_fill0,
                    )
                }
                if (post.url.isNotEmpty()) AppMenuItem(
                    stringResource(R.string.all_sites_search_next_1, (PartitionNames.label(hit.siteKey) ?: hit.siteKey)),
                    { cardMenu = false; runCatching { uriHandler.openUri(post.url) } },
                    icon = R.drawable.ic_public_rounded_fill0,
                )
            }
        }
    }
    if (accountSheet) AccountSheet(online, "asmr") { accountSheet = false }
}
