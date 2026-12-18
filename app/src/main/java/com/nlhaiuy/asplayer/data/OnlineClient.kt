package com.nlhaiuy.asplayer.data

import android.net.Uri
import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.CatalogItem
import com.nlhaiuy.asplayer.core.FavoriteCodec
import com.nlhaiuy.asplayer.core.FlexibleBooleanSerializer
import com.nlhaiuy.asplayer.core.FlexibleLongSerializer
import com.nlhaiuy.asplayer.core.FlexibleStringSerializer
import com.nlhaiuy.asplayer.core.OnlineMarks
import com.nlhaiuy.asplayer.core.OnlineNode
import com.nlhaiuy.asplayer.core.OnlinePage
import com.nlhaiuy.asplayer.core.OnlinePlaylist
import com.nlhaiuy.asplayer.core.OnlineWork
import com.nlhaiuy.asplayer.core.OnlineWorkDto
import java.io.IOException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonElement
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** 请求失败的原因，可直接显示给用户。 */
class OnlineException(message: String, val httpCode: Int? = null) : Exception(message)

/**
 * Kikoeru 站点的配置：ASMRONE 与 EMOE（asmr.emoe.top）共用一套客户端/列表/详情，
 * 差异全收在这里（2026-12-18 实测 EMOE：搜索 /api/search?keyword=、封面不带 .jpg、
 * 每页固定 12 部、无播放列表/账号/热门、字幕参数无效、不支持 $va: 搜索语法、
 * 音轨混直连文件与 HLS 章节分片、标题带 AI 中文译文）。
 */
data class KikoeruConfig(
    val key: String,
    val name: String,
    val bases: List<String>,
    val webUrl: String,
    /** 搜索走 /api/search?keyword=（EMOE）；否则 /api/search/{词}（ASMRONE）。 */
    val searchByKeyword: Boolean = false,
    val coverSuffix: String = ".jpg",
    val pageSize: Int = 20,
    val hasAccount: Boolean = true,
    val hasPopular: Boolean = true,
    /** 页签排序集：接口 order 值 → 显示名。 */
    val orders: List<Pair<String, String>>,
    /** RJ 号补零到 8 位（EMOE 无 source_id，id 即 RJ 数字）。 */
    val padCode: Boolean = false,
    /** 目录按文件名变体拆组、WAV 不作默认（EMOE 多版本平铺）。 */
    val splitVariants: Boolean = false,
    /** 有 AI 中文标题，列表/详情给翻译切换。 */
    val translate: Boolean = false,
) {
    companion object {
        val ASMR = KikoeruConfig(
            key = "asmr",
            name = com.nlhaiuy.asplayer.core.PartitionNames.ASMR,
            bases = listOf(
                "https://api.asmr-200.com/api",
                "https://api.asmr.one/api",
                "https://api.asmr-100.com/api",
                "https://api.asmr-300.com/api",
            ),
            webUrl = "https://asmr.one/",
            orders = listOf(
                "release" to "最新",
                "popular" to "热门",
                "dl_count" to "销量",
                "rate_average_2dp" to "评分",
            ),
        )
        val EMOE = KikoeruConfig(
            key = "emoe",
            name = com.nlhaiuy.asplayer.core.PartitionNames.EMOE,
            bases = listOf("https://asmr.emoe.top/api"),
            webUrl = "https://asmr.emoe.top/",
            searchByKeyword = true,
            coverSuffix = "",
            pageSize = 12,
            hasAccount = false,
            hasPopular = false,
            orders = listOf(
                "release" to "最新",
                "dl_count" to "销量",
                "rate_average_2dp" to "评分",
            ),
            padCode = true,
            splitVariants = true,
            translate = true,
        )
        val ALL = listOf(ASMR, EMOE)
        fun of(key: String): KikoeruConfig = ALL.firstOrNull { it.key == key } ?: ASMR
    }
}

/**
 * Kikoeru 接口客户端（ASMRONE / EMOE 共用，差异见 [KikoeruConfig]）。
 * 几个镜像域名返回相同内容，请求失败时依次尝试，成功的那个记作首选。
 * 须在后台线程调用。请求/响应均为 @Serializable 类型化模型。
 */
class OnlineClient(private val http: Http, val config: KikoeruConfig = KikoeruConfig.ASMR) {
    val defaults = config.bases

    @Volatile var preferred: String? = null
    @Volatile var token: String? = null

    private fun bases(): List<String> = listOfNotNull(preferred) + defaults.filter { it != preferred }

    /** 封面图片地址，随首选域名变化。 */
    fun cover(id: Long): String = "${bases().first()}/cover/$id${config.coverSuffix}?type=main"

    private fun call(path: String, method: String = "GET", body: String? = null): String {
        var failure: Exception = OnlineException("无法连接服务器")
        for (base in bases()) {
            try {
                val request = Request.Builder().url(base + path)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android) ASPlayer")
                    .header("Accept", "application/json")
                    .apply { token?.let { header("Authorization", "Bearer $it") } }
                    .method(method, body?.toRequestBody("application/json".toMediaType()))
                    .build()
                http.client(8, 20).newCall(request).execute().use { response ->
                    val code = response.code
                    if (code >= 500) {
                        failure = OnlineException("服务器暂时不可用（$code）", code)
                        continue
                    }
                    val text = response.body?.string().orEmpty()
                    preferred = base
                    if (code == 401) throw OnlineException("登录状态已失效，请重新登录", code)
                    if (code !in 200..299) throw OnlineException(errorMessage(text) ?: "请求失败（$code）", code)
                    return text
                }
            } catch (e: OnlineException) {
                if (e.message?.startsWith("服务器暂时") == true) continue
                throw e
            } catch (e: IOException) {
                failure = OnlineException("无法连接服务器，请检查网络或代理")
            }
        }
        throw failure
    }

    @Serializable
    private data class ErrorDto(
        val error: String? = null,
        val errors: List<ErrorItemDto> = emptyList(),
    ) {
        @Serializable
        data class ErrorItemDto(val msg: String? = null)
    }

    private fun errorMessage(text: String): String? {
        val dto = runCatching { AppJson.decodeFromString<ErrorDto>(text) }.getOrNull() ?: return null
        val error = dto.error?.takeIf { it.isNotBlank() }
        if (error != null && (error.contains("jwt", true) || error.contains("authorization", true) || error.contains("unauthorized", true))) {
            return "登录状态已失效，请重新登录"
        }
        return error ?: dto.errors.firstNotNullOfOrNull { it.msg?.takeIf { m -> m.isNotBlank() } }
    }

    @Serializable
    private data class WorksPageDto(
        // 逐条解码：一部作品字段异常不拖垮整页
        val works: List<JsonElement> = emptyList(),
        val pagination: PaginationDto? = null,
    ) {
        @Serializable
        data class PaginationDto(@Serializable(with = FlexibleLongSerializer::class) val totalCount: Long = 0)
    }

    private fun page(text: String): OnlinePage {
        val dto = runCatching { AppJson.decodeFromString<WorksPageDto>(text) }.getOrNull()
            ?: throw OnlineException("返回内容无法识别")
        val works = dto.works.mapNotNull { element ->
            runCatching { AppJson.decodeFromJsonElement(OnlineWorkDto.serializer(), element) }
                .getOrNull()?.toWork()?.let(::fixCode)
        }
        return OnlinePage(works, dto.pagination?.totalCount?.toInt() ?: works.size)
    }

    /** 本人按收听状态标记的作品。 */
    fun reviews(page: Int, progress: String): OnlinePage =
        page(call("/review?order=updated_at&sort=desc&page=$page&filter=$progress"))

    fun playlists(): List<OnlinePlaylist> = allPlaylists().filter { !it.hidden }

    @Serializable
    private data class PlaylistDto(
        @Serializable(with = FlexibleStringSerializer::class) val id: String? = null,
        val name: String? = null,
        @SerialName("works_count") @Serializable(with = FlexibleLongSerializer::class) val worksCount: Long = 0,
        @SerialName("latestWorkID") @Serializable(with = FlexibleLongSerializer::class) val latestWorkId: Long = 0,
        val mainCoverUrl: String? = null,
        val description: String? = null,
        @Serializable(with = FlexibleBooleanSerializer::class) val exist: Boolean = false,
    ) {
        fun toPlaylist(): OnlinePlaylist? = OnlinePlaylist(
            id ?: return null,
            name?.takeIf { it.isNotBlank() } ?: return null,
            worksCount.toInt(),
            // 接口若直接给了封面作品就用它，否则界面会取列表里的第一部
            latestWorkId.takeIf { it > 0 }
                ?: mainCoverUrl?.substringAfter("/cover/", "")?.takeWhile { it.isDigit() }?.toLongOrNull() ?: 0,
            description.orEmpty(),
        )
    }

    @Serializable
    private data class PlaylistsDto(val playlists: List<JsonElement> = emptyList())

    private fun allPlaylists(): List<OnlinePlaylist> {
        val dto = runCatching {
            AppJson.decodeFromString<PlaylistsDto>(call("/playlist/get-playlists?page=1&pageSize=100&filterBy=all"))
        }.getOrNull() ?: return emptyList()
        return dto.playlists.mapNotNull { element ->
            runCatching { AppJson.decodeFromJsonElement(PlaylistDto.serializer(), element) }
                .getOrNull()?.toPlaylist()
        }
    }

    /** 同步收藏用的分片列表，按序号排好。 */
    fun syncShards(): List<OnlinePlaylist> =
        allPlaylists().mapNotNull { p -> FavoriteCodec.shardIndex(p.name)?.let { it to p } }.sortedBy { it.first }.map { it.second }

    fun playlistWorks(id: String, page: Int): OnlinePage =
        page(call("/playlist/get-playlist-works?id=$id&page=$page&pageSize=20"))

    /** 作品在本人各播放列表里的情况。 */
    fun marks(workId: Long): OnlineMarks {
        val items = runCatching {
            AppJson.decodeFromString<List<JsonElement>>(
                call("/playlist/get-work-exist-status-in-my-playlists?workID=$workId")
            )
        }.getOrDefault(emptyList())
        val lists = items.mapNotNull { element ->
            val dto = runCatching { AppJson.decodeFromJsonElement(PlaylistDto.serializer(), element) }
                .getOrNull() ?: return@mapNotNull null
            dto.toPlaylist()?.takeIf { !it.hidden }?.let { it to dto.exist }
        }
        return OnlineMarks(work(workId)?.progress, lists)
    }

    @Serializable
    private data class ProgressRequest(@SerialName("work_id") val workId: Long, val progress: String)

    /** 传 null 清除标记。 */
    fun setProgress(workId: Long, progress: String?) {
        if (progress == null) call("/review?work_id=$workId", "DELETE")
        else call("/review", "PUT", AppJson.encodeToString(ProgressRequest(workId, progress)))
    }

    @Serializable
    private data class AddWorksRequest(val id: String, val works: List<String>)

    @Serializable
    private data class RemoveWorksRequest(val id: String, val works: List<Long>)

    fun addToPlaylist(id: String, code: String) {
        call("/playlist/add-works-to-playlist", "POST", AppJson.encodeToString(AddWorksRequest(id, listOf(code))))
    }

    fun removeFromPlaylist(id: String, workId: Long) {
        call("/playlist/remove-works-from-playlist", "POST", AppJson.encodeToString(RemoveWorksRequest(id, listOf(workId))))
    }

    @Serializable
    private data class CreatePlaylistRequest(
        val name: String,
        val description: String,
        val privacy: Int,
        val locale: String = "zh-CN",
    )

    /** privacy：0 私享，1 不公开，2 公开。 */
    fun createPlaylist(name: String, description: String = "", privacy: Int = 0): OnlinePlaylist {
        val body = AppJson.encodeToString(CreatePlaylistRequest(name, description, privacy))
        return runCatching { AppJson.decodeFromString<PlaylistDto>(call("/playlist/create-playlist", "POST", body)) }
            .getOrNull()?.toPlaylist() ?: throw OnlineException("创建失败")
    }

    @Serializable
    private data class EditPlaylistRequest(val id: String, val data: Data) {
        @Serializable
        data class Data(val name: String, val privacy: Int, val description: String)
    }

    fun editPlaylist(id: String, name: String, description: String, privacy: Int = 0) {
        call(
            "/playlist/edit-playlist-metadata", "POST",
            AppJson.encodeToString(EditPlaylistRequest(id, EditPlaylistRequest.Data(name, privacy, description))),
        )
    }

    @Serializable
    private data class IdRequest(val id: String)

    fun deletePlaylist(id: String) {
        call("/playlist/delete-playlist", "POST", AppJson.encodeToString(IdRequest(id)))
    }

    val POPULAR = "popular"

    @Serializable
    private data class PopularRequest(
        val keyword: String,
        val page: Int,
        val pageSize: Int = 20,
        val subtitle: Int,
        val localSubtitledWorks: List<String> = emptyList(),
        val withPlaylistStatus: List<String> = emptyList(),
    )

    /** 关键字为空时列出全部；支持 `$va:名字$`、`$tag:标签$`、`$circle:社团$` 等站内语法。 */
    fun works(page: Int, order: String, subtitleOnly: Boolean, keyword: String): OnlinePage {
        // 近期热门：站内专门的推荐接口，最多 100 部，不支持排序参数
        if (order == POPULAR) {
            val body = AppJson.encodeToString(
                PopularRequest(
                    keyword = keyword.trim().ifEmpty { " " },
                    page = page,
                    subtitle = if (subtitleOnly) 1 else 0,
                )
            )
            return page(call("/recommender/popular", "POST", body))
        }
        if (config.searchByKeyword) {
            // EMOE：不支持 $va:名字$ 等站内语法，词条降级为纯名字；筛选词条直接去掉
            val plain = keyword.replace(Regex("""\$(rate|sell|duration|age):[^$]*\$"""), " ")
                .replace(Regex("""\$\w+:([^$]+)\$"""), "$1")
                .trim().replace(Regex("""\s+"""), " ")
            val query = "order=$order&sort=desc&page=$page"
            val path = if (plain.isBlank()) "/works?$query"
                else "/search?keyword=${Uri.encode(plain)}&$query"
            return page(call(path))
        }
        val query = "order=$order&sort=desc&page=$page&pageSize=${config.pageSize}&subtitle=${if (subtitleOnly) 1 else 0}" +
            "&includeTranslationWorks=true"
        val path = if (keyword.isBlank()) "/works?$query" else "/search/${Uri.encode(keyword.trim())}?$query"
        return page(call(path))
    }

    @Serializable
    private data class CatalogDto(
        val name: String? = null,
        @Serializable(with = FlexibleLongSerializer::class) val count: Long = 0,
        @Serializable(with = FlexibleStringSerializer::class) val id: String? = null,
    )

    /** 标签、声优、社团目录（需要登录），用于搜索联想。 */
    fun catalog(): List<CatalogItem> = buildList {
        fun load(path: String, kind: String) {
            val items = runCatching { AppJson.decodeFromString<List<JsonElement>>(call(path)) }
                .getOrDefault(emptyList())
            items.forEach { element ->
                val dto = runCatching { AppJson.decodeFromJsonElement(CatalogDto.serializer(), element) }
                    .getOrNull() ?: return@forEach
                dto.name?.takeIf { it.isNotBlank() }?.let { add(CatalogItem(kind, it, dto.count, dto.id.orEmpty())) }
            }
        }
        load("/tags", "tag")
        load("/vas", "va")
        load("/circles", "circle")
    }

    /** 部分线路只挂了 /work 或 /workInfo 其中一个，先试前者，失败再试后者。 */
    fun work(id: Long): OnlineWork? = try {
        decodeWork(call("/work/$id"))
    } catch (e: OnlineException) {
        runCatching { decodeWork(call("/workInfo/$id")) }.getOrNull() ?: throw e
    }

    private fun decodeWork(text: String): OnlineWork? =
        runCatching { AppJson.decodeFromString<OnlineWorkDto>(text) }.getOrNull()?.toWork()?.let(::fixCode)

    /** EMOE 无 source_id，编号由 id 补零拼 RJ 号；ASMRONE 原样。 */
    private fun fixCode(work: OnlineWork): OnlineWork =
        if (config.padCode && work.code == "RJ${work.id}")
            work.copy(code = "RJ" + work.id.toString().padStart(8, '0'))
        else work

    fun tracks(id: Long): List<OnlineNode> {
        val nodes = OnlineNode.parse(call("/tracks/$id"))
        // EMOE 的 HLS 章节分片是站内相对路径，补上站点域名
        val origin = bases().first().removeSuffix("/api")
        fun absolutize(list: List<OnlineNode>): List<OnlineNode> = list.map { node ->
            when (node) {
                is OnlineNode.Folder -> node.copy(children = absolutize(node.children))
                is OnlineNode.File ->
                    if (node.url.startsWith("/")) node.copy(url = origin + node.url) else node
            }
        }
        return absolutize(nodes)
    }

    class Login(val token: String, val name: String)

    @Serializable
    private data class LoginRequest(val name: String, val password: String)

    @Serializable
    private data class LoginDto(val token: String? = null, val user: UserDto? = null) {
        @Serializable
        data class UserDto(val name: String? = null)
    }

    fun login(name: String, password: String): Login {
        val body = AppJson.encodeToString(LoginRequest(name, password))
        val dto = runCatching { AppJson.decodeFromString<LoginDto>(call("/auth/me", "POST", body)) }
            .getOrNull() ?: throw OnlineException("返回内容无法识别")
        val token = dto.token?.takeIf { it.isNotBlank() } ?: throw OnlineException("登录失败")
        return Login(token, dto.user?.name?.takeIf { it.isNotBlank() } ?: name)
    }
}
