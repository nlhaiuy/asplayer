package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.Emoe
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.SitePage
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.SiteQuery
import kotlinx.coroutines.Dispatchers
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

/**
 * EMOE（asmr.emoe.top，Kikoeru fork）接口；字段解析在 core/Emoe.kt。
 * 匿名可浏览；登录后带 Bearer token，收藏/进度走 /api/review、历史走 /api/histroy，
 * 与 ASMRONE 同接口族（登录 POST /api/auth/me、标记 PUT/DELETE /api/review）。
 */
class EmoeClient(private val http: Http) {
    @Volatile var token: String? = null

    suspend fun list(query: SiteQuery, order: String, page: Int, source: String = "all", nsfw: String = "0"): SitePage {
        val keyword = when (query) {
            SiteQuery.Home -> null
            is SiteQuery.Search -> query.text
            is SiteQuery.Term -> query.label
        }
        val url = (Emoe.BASE + if (keyword == null) "/api/works" else "/api/search").toHttpUrl().newBuilder()
            .apply { if (keyword != null) addQueryParameter("keyword", keyword) }
            .addQueryParameter("order", order)
            .apply { if (source != "all") addQueryParameter("source", source) }
            .apply { if (nsfw != "0") addQueryParameter("nsfw", nsfw) }
            .addQueryParameter("sort", "desc")
            .addQueryParameter("page", page.toString())
            .build()
        val root = getJson(url.toString()) as? JsonObject ?: return SitePage(emptyList(), false)
        return Emoe.parsePage(root, source)
    }

    suspend fun detail(post: SitePost): SiteDetail? {
        val id = post.key.removePrefix("emoe:").toLongOrNull() ?: return null
        val work = getJson("${Emoe.BASE}/api/work/$id") as? JsonObject ?: return null
        val tracks = getJson("${Emoe.BASE}/api/tracks/$id") as? JsonArray ?: JsonArray(emptyList())
        return Emoe.detail(work, tracks, post)
    }

    // ---- 账号（无自助注册，账号由站长创建） ----

    /** 登录：成功返回令牌与用户名；失败抛带站内文案的 [OnlineException]（如“用户名或密码错误.”）。 */
    suspend fun login(name: String, password: String): Emoe.Login {
        val body = buildJsonObject {
            put("name", name)
            put("password", password)
        }.toString()
        val root = request("${Emoe.BASE}/api/auth/me", "POST", body) as? JsonObject
            ?: throw OnlineException("返回内容无法识别")
        return Emoe.parseLogin(root, name)
            ?: throw OnlineException(Emoe.errorOf(root) ?: "登录失败")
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
        return Emoe.parseReviews(root, progress)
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
        Emoe.parseHistory(request("${Emoe.BASE}/api/histroy"))

    private suspend fun getJson(url: String): JsonElement? = try {
        request(url)
    } catch (e: OnlineException) {
        // 详情/列表的 404 是“没有这部作品”，按空处理；其余错误照常抛给界面
        if (e.httpCode == 404) null else throw e
    }

    private suspend fun request(url: String, method: String = "GET", body: String? = null): JsonElement? =
        withContext(Dispatchers.IO) {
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
                        Emoe.errorOf(root as? JsonObject) ?: "登录状态已失效，请重新登录",
                        response.code,
                    )
                }
                if (response.code !in 200..299) {
                    throw OnlineException(
                        Emoe.errorOf(root as? JsonObject) ?: "网站返回 ${response.code}",
                        response.code,
                    )
                }
                root
            }
        }
}
