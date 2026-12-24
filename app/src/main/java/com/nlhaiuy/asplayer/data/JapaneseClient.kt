package com.nlhaiuy.asplayer.data
import kotlinx.serialization.decodeFromString

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.nlhaiuy.asplayer.core.Japanese
import com.nlhaiuy.asplayer.core.JapaneseParser
import com.nlhaiuy.asplayer.core.JpDetail
import com.nlhaiuy.asplayer.core.JpPage
import com.nlhaiuy.asplayer.core.JpQuery
import com.nlhaiuy.asplayer.core.JpSort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import com.nlhaiuy.asplayer.core.AppJson
import okhttp3.Request
import kotlin.coroutines.resume
import com.nlhaiuy.asplayer.R

/** 需要人通过 Cloudflare 的验证（验证码）才能继续。 */
class JapaneseChallenge(val url: String, message: String) : Exception(message)

class JapaneseException(message: String) : Exception(message)

/**
 * japaneseasmr.com 的网页读取。先用普通请求；被 Cloudflare 拦下（403 且带 cf-mitigated: challenge）
 * 就改用后台 WebView 加载，让它的脚本验证自己跑完再取回网页；还不行就抛 [JapaneseChallenge]，
 * 由界面打开可见的 WebView 让人通过验证。
 */
class JapaneseClient(context: Context, private val http: Http) {
    private val context: Context = context.applicationContext
    private val CHALLENGE_TITLE = "Just a moment..."


    /** 一旦被拦过，之后的网页都直接走 WebView（它带着通过验证后的 cookie）。 */
    @Volatile
    private var viaBrowser = false

    /** WebView 与请求共用的 User-Agent：去掉 “; wv”，Cloudflare 对内嵌浏览器更宽松，且放行 cookie 只认拿到它的那个 UA。 */
    @SuppressLint("SetJavaScriptEnabled")
    fun userAgent(): String = WebSettings.getDefaultUserAgent(context).replace("; wv", "")

    suspend fun page(query: JpQuery, page: Int, sort: JpSort): JpPage {
        val html = html(JapaneseParser.listUrl(query, page, sort))
        // WordPress 在最后一页之后返回 404
        return if (html == null) JpPage(emptyList(), page, false) else JapaneseParser.parseList(html, page)
    }

    suspend fun post(id: Int): JpDetail? = html("${Japanese.BASE}/$id/")?.let { JapaneseParser.parsePost(it, id) }

    /** 返回网页，404 为 null。 */
    suspend fun html(url: String): String? {
        if (!viaBrowser) {
            when (val r = withContext(Dispatchers.IO) { plain(url) }) {
                is Plain.Page -> return r.html
                Plain.NotFound -> return null
                Plain.Challenged -> viaBrowser = true
            }
        }
        return try {
            withTimeout(25_000) { browser(url) }
        } catch (e: TimeoutCancellationException) {
            throw JapaneseChallenge(url, context.getString(R.string.japanese_client_url_1))
        }
    }

    private sealed interface Plain {
        data class Page(val html: String) : Plain
        data object NotFound : Plain
        data object Challenged : Plain
    }

    private fun plain(url: String): Plain {
        val request = Request.Builder().url(url)
            .header("User-Agent", userAgent())
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        return http.client(10, 20).newCall(request).execute().use { response ->
            when {
                response.code == 404 -> Plain.NotFound
                response.code == 403 && response.header("cf-mitigated") == "challenge" -> Plain.Challenged
                response.code in 200..299 -> Plain.Page(response.body?.bytes()?.toString(Charsets.UTF_8).orEmpty())
                else -> throw JapaneseException(context.getString(R.string.emoe_client_root_3, response.code))
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun browser(url: String): String? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine<String?> { cont ->
            val web = WebView(context)
            // JS 只为 Cloudflare 验证脚本开（审计 57）：文件/content 访问关死，
            // 主框架导航只许本站与 Cloudflare 验证域名
            web.settings.javaScriptEnabled = true
            web.settings.allowFileAccess = false
            web.settings.allowContentAccess = false
            web.settings.userAgentString = userAgent()
            var notFound = false
            web.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    request.isForMainFrame &&
                        !com.nlhaiuy.asplayer.core.HttpIdentity.webViewHostAllowed(request.url.host)
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (request.isForMainFrame && response.statusCode == 404) notFound = true
                }

                override fun onPageFinished(view: WebView, finished: String) {
                    if (!cont.isActive) return
                    view.evaluateJavascript("document.title") { title ->
                        // 验证页自己会在通过后重新加载真正的地址，到那时才取网页
                        if (!cont.isActive || title.orEmpty().contains(CHALLENGE_TITLE)) return@evaluateJavascript
                        if (notFound) {
                            cont.resume(null)
                            view.destroy()
                            return@evaluateJavascript
                        }
                        view.evaluateJavascript("document.documentElement.outerHTML") { raw ->
                            // 返回值是 JSON 编码的字符串
                            val html = runCatching { AppJson.decodeFromString<String>(raw.orEmpty()) }.getOrNull() ?: raw.orEmpty()
                            if (cont.isActive) cont.resume(html)
                            view.destroy()
                        }
                    }
                }
            }
            cont.invokeOnCancellation { web.post { web.destroy() } }
            web.loadUrl(url)
        }
    }
}
