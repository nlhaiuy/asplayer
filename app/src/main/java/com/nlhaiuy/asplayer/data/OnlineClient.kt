package com.nlhaiuy.asplayer.data

import android.net.Uri
import com.nlhaiuy.asplayer.core.Json
import com.nlhaiuy.asplayer.core.OnlineNode
import com.nlhaiuy.asplayer.core.OnlinePage
import com.nlhaiuy.asplayer.core.OnlineWork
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
        return map.str("error")
            ?: map["errors"].list().firstNotNullOfOrNull { it.obj()?.str("msg") }
    }

    /** 关键字为空时列出全部；支持 `$va:名字$`、`$tag:标签$`、`$circle:社团$` 等站内语法。 */
    fun works(page: Int, order: String, subtitleOnly: Boolean, keyword: String): OnlinePage {
        val query = "order=$order&sort=desc&page=$page&pageSize=20&subtitle=${if (subtitleOnly) 1 else 0}" +
            "&includeTranslationWorks=true"
        val path = if (keyword.isBlank()) "/works?$query" else "/search/${Uri.encode(keyword.trim())}?$query"
        val root = call(path).obj() ?: throw OnlineException("返回内容无法识别")
        val works = root["works"].list().mapNotNull { it.obj()?.let(OnlineWork::fromMap) }
        val total = root["pagination"].obj()?.long("totalCount")?.toInt() ?: works.size
        return OnlinePage(works, total)
    }

    fun work(id: Long): OnlineWork? = call("/work/$id").obj()?.let(OnlineWork::fromMap)

    fun tracks(id: Long): List<OnlineNode> = OnlineNode.parse(call("/tracks/$id"))

    class Login(val token: String, val name: String)

    fun login(name: String, password: String): Login {
        val body = Json.write(mapOf("name" to name, "password" to password))
        val root = call("/auth/me", "POST", body).obj() ?: throw OnlineException("返回内容无法识别")
        val token = root.str("token") ?: throw OnlineException("登录失败")
        return Login(token, root["user"].obj()?.str("name") ?: name)
    }
}
