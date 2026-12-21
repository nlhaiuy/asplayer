package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.OnlineViewModel
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.data.AllSiteResult

/**
 * 全站搜索结果页：四在线站并发搜一个 RJ 号，按站分组，先到先显示。
 * 收录的站显示作品卡片，点进该站详情（压当前栈，返回弹回本页）；
 * 无收录显示无结果，超时/失败标未查准可单站重试。
 */
@Composable
internal fun AllSitesSearchScreen(online: OnlineViewModel, navigator: Navigator, code: String) {
    val sites = listOf("asmr", "jp", "a18", "jasmr", "emoe")
    // siteKey -> 结果；不在表里是还在查
    val results = remember(code) { mutableStateMapOf<String, AllSiteResult>() }
    LaunchedEffect(code) {
        online.searchAllSites(code) { results[it.siteKey] = it }
    }
    Page(title = "全站搜索 $code", onBack = { navigator.popTop() }) {
        sites.forEach { siteKey ->
            item(key = siteKey, contentType = "all-sites-site") {
                SectionTitle(PartitionNames.label(siteKey))
                val result = results[siteKey]
                when {
                    result == null -> Row(
                        Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(
                            "搜索中…",
                            Modifier.padding(start = 10.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    result.unsure -> Row(
                        Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "未查准",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = {
                            results.remove(siteKey)
                            online.searchSite(code, siteKey) { results[it.siteKey] = it }
                        }) { Text("重试") }
                    }
                    result.hit == null -> Text(
                        "无结果",
                        Modifier.padding(start = 4.dp, bottom = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> {
                        val hit = result.hit
                        Box(Modifier.fillMaxWidth()) {
                            val work = hit.work
                            val post = hit.post
                            WorkCard(
                                cover = work?.let { online.cover(it.id) } ?: post?.cover,
                                coverFallbacks = post?.coverFallbacks.orEmpty(),
                                title = work?.title ?: post?.title.orEmpty(),
                                subtitle = work?.circle.orEmpty()
                                    .ifEmpty { post?.circle ?: post?.date.orEmpty() },
                                trailingSubtitle = work?.voices?.joinToString("、")
                                    ?.takeIf { it.isNotEmpty() } ?: post?.cv,
                                modifier = Modifier.fillMaxWidth(0.5f),
                                onClick = {
                                    when {
                                        work != null -> {
                                            online.openOnlineWork(work)
                                            navigator.openOnlineWork(work.id)
                                        }
                                        post != null -> {
                                            online.browse(hit.siteKey)?.open(post)
                                            navigator.openSiteWork(hit.siteKey, post.key)
                                        }
                                    }
                                },
                                coverOverlay = {
                                    CoverTag(
                                        code,
                                        Modifier.align(Alignment.BottomStart).padding(6.dp),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
