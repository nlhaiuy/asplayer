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
import com.nlhaiuy.asplayer.R

/** 请求失败的原因，可直接显示给用户。 */
class OnlineException(message: String, val httpCode: Int? = null, val kind: Kind = Kind.OTHER) : Exception(message) {
    enum class Kind { OTHER, PARSE, SERVER_UNAVAILABLE }
}

/**
 * ASMRONE 的接口客户端。几个镜像域名返回相同内容，请求失败时依次尝试，
 * 成功的那个记作首选。须在后台线程调用。请求/响应均为 @Serializable 类型化模型。
 */
class OnlineClient(private val context: android.content.Context, private val http: Http) {
    val defaults = listOf(
        "https://api.asmr-200.com/api",
        "https://api.asmr.one/api",
        "https://api.asmr-100.com/api",
        "https://api.asmr-300.com/api",
    )

    @Volatile var preferred: String? = null
    @Volatile var token: String? = null

    /**
     * 请求地址序列（审计 23）：默认镜像之间可回退（同一服务的不同域名）；
     * 自定义地址只用它自己，失败不回退默认镜像——否则登录密码与令牌会
     * 被发往用户没指定的主机。自定义地址已在 AccountRepository 校验 https。
     */
    private fun bases(): List<String> {
        val pref = preferred ?: return defaults
        return if (pref in defaults) listOf(pref) + defaults.filter { it != pref }
        else listOf(pref)
    }

    /** 封面图片地址，随首选域名变化。 */
    fun cover(id: Long): String = "${bases().first()}/cover/$id.jpg?type=main"

    private fun call(path: String, method: String = "GET", body: String? = null): String {
        var failure: Exception = OnlineException(context.getString(R.string.online_client_failure_1))
        for (base in bases()) {
            try {
                val request = Request.Builder().url(base + path)
                    .header("User-Agent", com.nlhaiuy.asplayer.core.HttpIdentity.APP_UA)
                    .header("Accept", "application/json")
                    .apply { token?.let { header("Authorization", "Bearer $it") } }
                    .method(method, body?.toRequestBody("application/json".toMediaType()))
                    .build()
                http.client(8, 20).newCall(request).execute().use { response ->
                    val code = response.code
                    if (code >= 500) {
                        failure = OnlineException(context.getString(R.string.online_client_code_1, code), code, OnlineException.Kind.SERVER_UNAVAILABLE)
                        continue
                    }
                    val text = response.body?.string().orEmpty()
                    preferred = base
                    if (code == 401) throw OnlineException(context.getString(R.string.emoe_client_root_2), code)
                    if (code !in 200..299) throw OnlineException(errorMessage(text) ?: context.getString(R.string.online_client_text_1, code), code)
                    return text
                }
            } catch (e: OnlineException) {
                if (e.kind == OnlineException.Kind.SERVER_UNAVAILABLE) continue
                throw e
            } catch (e: IOException) {
                failure = OnlineException(context.getString(R.string.online_client_text_3))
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
            return context.getString(R.string.emoe_client_root_2)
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
            ?: throw OnlineException(context.getString(R.string.emoe_client_root_1), kind = OnlineException.Kind.PARSE)
        val works = dto.works.mapNotNull { element ->
            runCatching { AppJson.decodeFromJsonElement(OnlineWorkDto.serializer(), element) }
                .getOrNull()?.toWork()
        }
        return OnlinePage(works, dto.pagination?.totalCount?.toInt() ?: works.size)
    }

    /**
     * 本人按收听状态标记的作品：按标记更新时间倒序，新改档的排最前。
     * pageSize 写死 20 与其他列表一致，本地成员增删的翻页衔接按这个页长算。
     */
    fun reviews(page: Int, progress: String): OnlinePage =
        page(call("/review?order=updated_at&sort=desc&page=$page&pageSize=20&filter=$progress"))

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

    /**
     * 全部播放列表，分页拉全。拉取失败抛错、绝不返回空表——
     * 同步靠它区分「云端无数据」与「没拉到」，混为一谈会新建重复分片把同步楔死。
     */
    private fun allPlaylists(): List<OnlinePlaylist> {
        val result = mutableListOf<OnlinePlaylist>()
        var page = 1
        while (true) {
            val dto = runCatching {
                AppJson.decodeFromString<PlaylistsDto>(
                    call("/playlist/get-playlists?page=$page&pageSize=100&filterBy=all")
                )
            }.getOrElse { throw OnlineException(context.getString(R.string.online_client_dto_1)) }
            result += dto.playlists.mapNotNull { element ->
                runCatching { AppJson.decodeFromJsonElement(PlaylistDto.serializer(), element) }
                    .getOrNull()?.toPlaylist()
            }
            if (dto.playlists.size < 100) break
            page++
        }
        return result
    }

    /** 同步收藏用的分片列表（含同序号重复分片，选组在 FavoriteCodec.selectShards），按序号排好。 */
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
            .getOrNull()?.toPlaylist() ?: throw OnlineException(context.getString(R.string.online_view_model_created_1))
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
        val (apiOrder, sort) = com.nlhaiuy.asplayer.core.OnlineOrders.apiParams(order)
        val query = "order=$apiOrder&sort=$sort&page=$page&pageSize=20&subtitle=${if (subtitleOnly) 1 else 0}" +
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
        runCatching { AppJson.decodeFromString<OnlineWorkDto>(text) }.getOrNull()?.toWork()

    fun tracks(id: Long): List<OnlineNode> = OnlineNode.parse(call("/tracks/$id"))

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
            .getOrNull() ?: throw OnlineException(context.getString(R.string.emoe_client_root_1), kind = OnlineException.Kind.PARSE)
        val token = dto.token?.takeIf { it.isNotBlank() } ?: throw OnlineException(context.getString(R.string.account_repository_result_1))
        return Login(token, dto.user?.name?.takeIf { it.isNotBlank() } ?: name)
    }
}
