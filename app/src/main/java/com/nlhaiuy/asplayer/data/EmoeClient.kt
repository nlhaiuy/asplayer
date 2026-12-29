package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.ui.text

import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.CatalogItem
import com.nlhaiuy.asplayer.core.Emoe
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.SitePage
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.SiteQuery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import com.nlhaiuy.asplayer.R

/**
 * EMOE（asmr.emoe.top，Kikoeru fork）接口；字段解析在 core/Emoe.kt。
 * 会员制：全部接口要登录。令牌单一数据源在 Store，[tokenProvider] 每次请求
 * 等 secrets 灌入后读真值，不在本类缓存第二份（冷启动先开分区也不会拿空令牌发请求）；
 * 媒体地址拼 ?token=（见 Emoe.mediaUrl）。收藏/进度走 /api/review、历史走 /api/histroy。
 */
class EmoeClient(
    private val context: android.content.Context,
    private val http: Http,
    private val tokenProvider: suspend () -> String?,
) {

    suspend fun list(query: SiteQuery, order: String, page: Int, source: String = "all", nsfw: String = "0", subtitleOnly: Boolean = false): SitePage {
        // 搜索统一走网站高级搜索：搜索框芯片（标签/声优/社团带 id）+ 关键词/番号拼成条件数组；
        // 旧分类页（Term）也转成同一条件，不再按名称模糊搜。无条件就是普通列表。
        val conditions = when (query) {
            SiteQuery.Home -> emptyList()
            is SiteQuery.Search -> Emoe.conditions(query.text)
            is SiteQuery.Term -> Emoe.conditions(Emoe.termToken(query.path, query.label) ?: query.label)
        }
        val url = (Emoe.BASE + if (conditions.isEmpty()) "/api/works" else "/api/search").toHttpUrl().newBuilder()
            .apply {
                if (conditions.isNotEmpty()) {
                    addQueryParameter("keyword", Emoe.advanceKeyword(conditions))
                    addQueryParameter("isAdvance", "1")
                }
            }
            .addQueryParameter("order", order)
            // 筛选在列表和搜索都带：来源全部发空串、分级不限发 0，与网站前端一致
            .addQueryParameter("source", if (source == "all") "" else source)
            .addQueryParameter("nsfw", nsfw)
            .addQueryParameter("lyric", Emoe.lyricParam(subtitleOnly))
            .addQueryParameter("sort", "desc")
            .addQueryParameter("page", page.toString())
            .build()
        val root = getJson(url.toString()) as? JsonObject ?: return SitePage(emptyList(), false)
        return Emoe.parsePage(root, source, tokenProvider()) { it?.let { v -> context.text(v) } }
    }

    @Volatile private var catalogCache: List<CatalogItem>? = null
    private val catalogMutex = Mutex()

    /** 搜索候选目录（标签/声优/社团带计数）：三份列表并发取，进程内缓存一份，失败不缓存下次重试。 */
    suspend fun catalog(): List<CatalogItem> {
        catalogCache?.let { return it }
        // 解析在 Default：调用方是界面 LaunchedEffect（主线程），三份大列表的
        // parseCatalog 不能占主线程；取数本身在 getJson 内切 IO（审计 23）
        return withContext(Dispatchers.Default) {
            catalogMutex.withLock {
                catalogCache?.let { return@withLock it }
                val items = coroutineScope {
                    listOf("tag" to "/api/tags", "va" to "/api/vas", "circle" to "/api/circles")
                        .map { (kind, path) -> async { Emoe.parseCatalog(kind, getJson(Emoe.BASE + path)) } }
                        .flatMap { it.await() }
                }
                if (items.isNotEmpty()) catalogCache = items
                items
            }
        }
    }

    suspend fun detail(post: SitePost): SiteDetail? {
        val id = post.key.removePrefix("emoe:").toLongOrNull() ?: return null
        val work = getJson("${Emoe.BASE}/api/work/$id") as? JsonObject ?: return null
        val tracks = getJson("${Emoe.BASE}/api/tracks/$id") as? JsonArray ?: JsonArray(emptyList())
        return Emoe.detail(work, tracks, post, tokenProvider()) { it?.let { v -> context.text(v) } }
    }

    // ---- 账号（无自助注册，账号由站长创建） ----

    /** 登录：成功返回令牌与用户名；失败抛带站内文案的 [OnlineException]（如“用户名或密码错误.”）。 */
    suspend fun login(name: String, password: String): Emoe.Login {
        val body = buildJsonObject {
            put("name", name)
            put("password", password)
        }.toString()
        val root = request("${Emoe.BASE}/api/auth/me", "POST", body, auth = false) as? JsonObject
            ?: throw OnlineException(context.getString(R.string.emoe_client_root_1), kind = OnlineException.Kind.PARSE)
        return Emoe.parseLogin(root, name)
            ?: throw OnlineException(Emoe.errorOf(root) ?: context.getString(R.string.account_repository_result_1))
    }

    /** 当前登录用户名；游客/令牌失效返回 null（失效时由调用方清掉本地令牌）。 */
    suspend fun me(): String? {
        val root = runCatching { request("${Emoe.BASE}/api/auth/me") }.getOrNull() as? JsonObject
            ?: return null
        return Emoe.parseMe(root)
    }

    /** 本人某档收听标记的作品（收藏=marked 想听，与 ASMRONE 同语义）。 */
    suspend fun reviews(progress: String, page: Int): SitePage {
        val url = "${Emoe.BASE}/api/review".toHttpUrl().newBuilder()
            .addQueryParameter("order", "updated_at")
            .addQueryParameter("sort", "desc")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("filter", progress)
            .build()
        val root = request(url.toString()) as? JsonObject ?: return SitePage(emptyList(), false)
        return Emoe.parseReviews(root, progress, tokenProvider())
    }

    /**
     * 设/清收听标记：PUT /api/review 带 starOnly=false&progressOnly=true 只动进度档位
     * （2026-12-21 真账号实测：少 starOnly 服务器 500“评价失败”，五档带齐全通），
     * 不覆盖站内已有的评分与评论文字；[progress] 为 null 时 DELETE 清除整条标记。
     */
    suspend fun setProgress(userName: String, workId: Long, progress: String?) {
        if (progress == null) {
            request("${Emoe.BASE}/api/review?work_id=$workId", "DELETE")
        } else {
            val body = buildJsonObject {
                put("user_name", userName)
                put("work_id", workId)
                put("progress", progress)
            }.toString()
            request("${Emoe.BASE}/api/review?starOnly=false&progressOnly=true", "PUT", body)
        }
    }

    /**
     * 播放上报云端历史：PUT /api/histroy，state 是站内播放状态
     * {queue:[{title,hash}], index, seconds}（2026-12-21 真账号实测形状与回读）。
     * 队列只带标题（本站音轨无站内 hash，hash 用标题占位，站内恢复时按标题对）。
     */
    suspend fun reportHistory(workId: Long, titles: List<String>, index: Int, seconds: Int) {
        request("${Emoe.BASE}/api/histroy", "PUT", Emoe.historyBody(workId, titles, index, seconds).toString())
    }

    /** 云端历史（站内拼写就是 histroy）；游客返回空列表。 */
    suspend fun history(): List<SitePost> =
        Emoe.parseHistory(request("${Emoe.BASE}/api/histroy"), tokenProvider())

    private suspend fun getJson(url: String): JsonElement? = try {
        request(url)
    } catch (e: OnlineException) {
        // 详情/列表的 404 是“没有这部作品”，按空处理；其余错误照常抛给界面
        if (e.httpCode == 404) null else throw e
    }

    private suspend fun request(
        url: String,
        method: String = "GET",
        body: String? = null,
        auth: Boolean = true,
    ): JsonElement? {
        // 登录请求不带旧令牌：过期/游客令牌会让服务端先拒，正确密码也登不上
        val token = if (auth) tokenProvider() else null
        return withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url)
                .header("Accept", "application/json")
                .header("Referer", Emoe.BASE + "/")
                .apply { token?.let { header("Authorization", "Bearer $it") } }
                .method(method, body?.toRequestBody("application/json".toMediaType()))
                .build()
            http.client(10, 20).newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                val root = runCatching { AppJson.parseToJsonElement(text) }.getOrNull()
                if (response.code == 401) {
                    // 登录密码错也是 401 带站内文案（“用户名或密码错误.”），优先用它，
                    // 没有文案才按令牌失效报
                    throw OnlineException(
                        Emoe.errorOf(root as? JsonObject) ?: context.getString(R.string.emoe_client_root_2),
                        response.code,
                    )
                }
                if (response.code !in 200..299) {
                    throw OnlineException(
                        Emoe.errorOf(root as? JsonObject) ?: context.getString(R.string.emoe_client_root_3, response.code),
                        response.code,
                    )
                }
                root
            }
        }
    }
}
