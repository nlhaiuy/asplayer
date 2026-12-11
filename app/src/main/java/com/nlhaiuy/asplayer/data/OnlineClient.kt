package com.nlhaiuy.asplayer.data

import android.net.Uri
import com.nlhaiuy.asplayer.core.CatalogItem
import com.nlhaiuy.asplayer.core.Json
import com.nlhaiuy.asplayer.core.OnlineMarks
import com.nlhaiuy.asplayer.core.OnlineNode
import com.nlhaiuy.asplayer.core.FavoriteCodec
import com.nlhaiuy.asplayer.core.RulesCodec
import com.nlhaiuy.asplayer.core.OnlinePlaylist
import com.nlhaiuy.asplayer.core.OnlinePage
import com.nlhaiuy.asplayer.core.OnlineWork
import com.nlhaiuy.asplayer.core.idString
import com.nlhaiuy.asplayer.core.list
import com.nlhaiuy.asplayer.core.long
import com.nlhaiuy.asplayer.core.obj
import com.nlhaiuy.asplayer.core.str
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 请求失败的原因，可直接显示给用户。 */
class OnlineException(message: String) : Exception(message)

/**
 * asmr.one 的接口客户端。几个镜像域名返回相同内容，请求失败时依次尝试，
 * 成功的那个记作首选。须在后台线程调用。
 */
object OnlineClient {
    val defaults = listOf(
        "https://api.asmr-200.com/api",
        "https://api.asmr.one/api",
        "https://api.asmr-100.com/api",
        "https://api.asmr-300.com/api",
    )

    @Volatile var preferred: String? = null
    @Volatile var token: String? = null

    private fun bases(): List<String> = listOfNotNull(preferred) + defaults.filter { it != preferred }

    /** 封面图片地址，随首选域名变化。 */
    fun cover(id: Long): String = "${bases().first()}/cover/$id.jpg?type=main"

    private fun call(path: String, method: String = "GET", body: String? = null): Any? {
        var failure: Exception = OnlineException("无法连接服务器")
        for (base in bases()) {
            try {
                val connection = URL(base + path).openConnection() as HttpURLConnection
                try {
                    connection.requestMethod = method
                    connection.connectTimeout = 8_000
                    connection.readTimeout = 20_000
                    connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) ASPlayer")
                    connection.setRequestProperty("Accept", "application/json")
                    token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
                    if (body != null) {
                        connection.doOutput = true
                        connection.setRequestProperty("Content-Type", "application/json")
                        connection.outputStream.use { it.write(body.toByteArray()) }
                    }
                    val code = connection.responseCode
                    if (code >= 500) {
                        failure = OnlineException("服务器暂时不可用（$code）")
                        continue
                    }
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val json = runCatching { Json.parse(text) }.getOrNull()
                    preferred = base
                    if (code == 401) throw OnlineException("登录状态已失效，请重新登录")
                    if (code !in 200..299) throw OnlineException(errorMessage(json) ?: "请求失败（$code）")
                    return json
                } finally {
                    connection.disconnect()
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

    private fun errorMessage(json: Any?): String? {
        val map = json.obj() ?: return null
        val text = map.str("error")
        if (text != null && (text.contains("jwt", true) || text.contains("authorization", true) || text.contains("unauthorized", true))) {
            return "登录状态已失效，请重新登录"
        }
        return text
            ?: map["errors"].list().firstNotNullOfOrNull { it.obj()?.str("msg") }
    }

    private fun page(root: Any?): OnlinePage {
        val map = root.obj() ?: throw OnlineException("返回内容无法识别")
        val works = map["works"].list().mapNotNull { it.obj()?.let(OnlineWork::fromMap) }
        return OnlinePage(works, map["pagination"].obj()?.long("totalCount")?.toInt() ?: works.size)
    }

    /** 本人按收听状态标记的作品。 */
    fun reviews(page: Int, progress: String): OnlinePage =
        page(call("/review?order=updated_at&sort=desc&page=$page&filter=$progress"))

    fun playlists(): List<OnlinePlaylist> = allPlaylists().filter { !it.hidden }

    private fun allPlaylists(): List<OnlinePlaylist> =
        call("/playlist/get-playlists?page=1&pageSize=100&filterBy=all").obj()?.get("playlists").list()
            .mapNotNull { it.obj()?.let(::playlist) }

    /** 同步收藏用的分片列表，按序号排好。 */
    fun syncShards(): List<OnlinePlaylist> =
        allPlaylists().mapNotNull { p -> FavoriteCodec.shardIndex(p.name)?.let { it to p } }.sortedBy { it.first }.map { it.second }

    /** 同步黑白名单和系列收藏用的分片列表，按序号排好。 */
    fun rulesShards(): List<OnlinePlaylist> =
        allPlaylists().mapNotNull { p -> RulesCodec.shardIndex(p.name)?.let { it to p } }.sortedBy { it.first }.map { it.second }

    private fun playlist(m: Map<*, *>): OnlinePlaylist? =
        OnlinePlaylist(
            m.str("id") ?: return null,
            m.str("name") ?: return null,
            m.long("works_count").toInt(),
            // 接口若直接给了封面作品就用它，否则界面会取列表里的第一部
            m.long("latestWorkID").takeIf { it > 0 }
                ?: m.str("mainCoverUrl")?.substringAfter("/cover/", "")?.takeWhile { it.isDigit() }?.toLongOrNull() ?: 0,
            (m["description"] as? String).orEmpty(),
        )

    fun playlistWorks(id: String, page: Int): OnlinePage =
        page(call("/playlist/get-playlist-works?id=$id&page=$page&pageSize=20"))

    /** 作品在本人各播放列表里的情况。 */
    fun marks(workId: Long): OnlineMarks {
        val lists = call("/playlist/get-work-exist-status-in-my-playlists?workID=$workId").list().mapNotNull { item ->
            val m = item.obj() ?: return@mapNotNull null
            playlist(m)?.takeIf { !it.hidden }?.let { it to (m["exist"] == true) }
        }
        return OnlineMarks(work(workId)?.progress, lists)
    }

    /** 传 null 清除标记。 */
    fun setProgress(workId: Long, progress: String?) {
        if (progress == null) call("/review?work_id=$workId", "DELETE")
        else call("/review", "PUT", Json.write(mapOf("work_id" to workId, "progress" to progress)))
    }

    fun addToPlaylist(id: String, code: String) {
        call("/playlist/add-works-to-playlist", "POST", Json.write(mapOf("id" to id, "works" to listOf(code))))
    }

    fun removeFromPlaylist(id: String, workId: Long) {
        call("/playlist/remove-works-from-playlist", "POST", Json.write(mapOf("id" to id, "works" to listOf(workId))))
    }

    /** privacy：0 私享，1 不公开，2 公开。 */
    fun createPlaylist(name: String, description: String = "", privacy: Int = 0): OnlinePlaylist {
        val body = Json.write(mapOf("name" to name, "description" to description, "privacy" to privacy, "locale" to "zh-CN"))
        return call("/playlist/create-playlist", "POST", body).obj()?.let(::playlist)
            ?: throw OnlineException("创建失败")
    }

    fun editPlaylist(id: String, name: String, description: String, privacy: Int = 0) {
        call("/playlist/edit-playlist-metadata", "POST",
            Json.write(mapOf("id" to id, "data" to mapOf("name" to name, "privacy" to privacy, "description" to description))))
    }

    fun deletePlaylist(id: String) {
        call("/playlist/delete-playlist", "POST", Json.write(mapOf("id" to id)))
    }

    const val POPULAR = "popular"

    /** 关键字为空时列出全部；支持 `$va:名字$`、`$tag:标签$`、`$circle:社团$` 等站内语法。 */
    fun works(page: Int, order: String, subtitleOnly: Boolean, keyword: String): OnlinePage {
        // 近期热门：站内专门的推荐接口，最多 100 部，不支持排序参数
        if (order == POPULAR) {
            val body = Json.write(
                mapOf(
                    "keyword" to keyword.trim().ifEmpty { " " },
                    "page" to page,
                    "pageSize" to 20,
                    "subtitle" to (if (subtitleOnly) 1 else 0),
                    "localSubtitledWorks" to emptyList<Any>(),
                    "withPlaylistStatus" to emptyList<Any>(),
                ),
            )
            return page(call("/recommender/popular", "POST", body))
        }
        val query = "order=$order&sort=desc&page=$page&pageSize=20&subtitle=${if (subtitleOnly) 1 else 0}" +
            "&includeTranslationWorks=true"
        val path = if (keyword.isBlank()) "/works?$query" else "/search/${Uri.encode(keyword.trim())}?$query"
        return page(call(path))
    }

    /** 标签、声优、社团目录（需要登录），用于搜索联想。 */
    fun catalog(): List<CatalogItem> = buildList {
        fun load(path: String, kind: String) {
            call(path).list().forEach { item ->
                val m = item.obj() ?: return@forEach
                m.str("name")?.let { add(CatalogItem(kind, it, m.long("count"), m.idString().orEmpty())) }
            }
        }
        load("/tags", "tag")
        load("/vas", "va")
        load("/circles", "circle")
    }

    /** 部分线路只挂了 /work 或 /workInfo 其中一个，先试前者，失败再试后者。 */
    fun work(id: Long): OnlineWork? = try {
        call("/work/$id").obj()?.let(OnlineWork::fromMap)
    } catch (e: OnlineException) {
        runCatching { call("/workInfo/$id").obj()?.let(OnlineWork::fromMap) }.getOrNull() ?: throw e
    }

    fun tracks(id: Long): List<OnlineNode> = OnlineNode.parse(call("/tracks/$id"))

    class Login(val token: String, val name: String)

    fun login(name: String, password: String): Login {
        val body = Json.write(mapOf("name" to name, "password" to password))
        val root = call("/auth/me", "POST", body).obj() ?: throw OnlineException("返回内容无法识别")
        val token = root.str("token") ?: throw OnlineException("登录失败")
        return Login(token, root["user"].obj()?.str("name") ?: name)
    }
}
