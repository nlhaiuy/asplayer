package com.nlhaiuy.asplayer.data

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.view.MotionEvent
import android.webkit.WebView
import android.webkit.WebViewClient
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.SitePage
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.SiteQuery
import com.nlhaiuy.asplayer.core.SiteStream
import com.nlhaiuy.asplayer.core.SiteTerm
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import kotlin.coroutines.resume

/**
 * hentaiasmr.moe：按 HentaiPark 内置插件 hentaiasmr.js 的做法抓 HTML，不用 REST。
 * 列表 article.loop-video（封面 img data-src、标题 a[title]、时长 .duration、分页 .pagination），
 * 分类 category/中文字幕|chinese|english|otome|erovoice，排序 ?filter=latest|popular|most-viewed|longest|random，
 * 搜索 ?s=，标签 tag/<tag>。详情 playlist.push({file,title}) 多轨（字幕 vtt/srt/lrc 一并），
 * 单轨 jwplayer setup 的 file；封面 og:image，图片/音频带 Referer（见 MediaReferer）。
 * Cloudflare 验证保留：浏览器 UA + 后台 WebView 过验证拿 cf_clearance cookie 重试。
 */
class HentaiAsmrClient(context: Context, private val http: Http) {
    private val context: Context = context.applicationContext
    @Volatile private var cookie: String? = null

    /** 与 WebView 共用 UA（去掉 ; wv）：OkHttp 默认 UA 被 Cloudflare 直接 403，放行 cookie 也只认拿到它的 UA。 */
    @SuppressLint("SetJavaScriptEnabled")
    private fun userAgent(): String = WebSettings.getDefaultUserAgent(context).replace("; wv", "")

    companion object {
        const val BASE = "https://hentaiasmr.moe"
        private val RJ = Regex("""RJ\d{5,12}""", RegexOption.IGNORE_CASE)
        private val ARTICLE = Regex("""<article\b[^>]*class="[^"]*loop-video[^"]*"[^>]*>(.*?)</article>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val ARTICLE_ID = Regex("""<article\b[^>]*\bid="post-(\d+)"""", RegexOption.IGNORE_CASE)
        private val LINK_TITLE = Regex("""<a\b[^>]*href="([^"]+)"[^>]*title="([^"]*)"|<a\b[^>]*title="([^"]*)"[^>]*href="([^"]+)"""", RegexOption.IGNORE_CASE)
        private val IMG = Regex("""<img\b[^>]*(?:data-src|data-lazy-src|src)="([^"]+)"""", RegexOption.IGNORE_CASE)
        private val DURATION = Regex("""class="[^"]*duration[^"]*"[^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)
        private val PAGINATION = Regex("""class="[^"]*pagination[^"]*"(.*?)</(?:div|nav|ul)>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val PAGE_LINK = Regex("""(?:/page/(\d+)|[?&]paged?=(\d+))""")
        private val OG_IMAGE = Regex("""<meta[^>]+property="og:image"[^>]+content="([^"]+)"|<meta[^>]+content="([^"]+)"[^>]+property="og:image"""", RegexOption.IGNORE_CASE)
        private val OG_TITLE = Regex("""<meta[^>]+property="og:title"[^>]+content="([^"]+)"|<meta[^>]+content="([^"]+)"[^>]+property="og:title"""", RegexOption.IGNORE_CASE)
        private val H1 = Regex("""<h1\b[^>]*>(.*?)</h1>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val PUBLISHED = Regex("""article:published_time"[^>]+content="([^"]+)"""", RegexOption.IGNORE_CASE)
        private val PUSH = Regex("""playlist\.push\(\s*\{(.*?)\}\s*\)""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val FILE_FIELD = Regex("""["']?file["']?\s*:\s*["']([^"']+)["']""")
        private val TITLE_FIELD = Regex("""["']?title["']?\s*:\s*["']([^"']*)["']""")
        private val JW_FILE = Regex("""jwplayer\([^)]*\)\.setup\(\s*\{.*?["']?file["']?\s*:\s*["']([^"']+)["']""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val MP3 = Regex("""https?://cdn\.hentaiasmr\.moe/mf/(\d+)/(\d+)\.mp3""")
        private val TERM_LINK = Regex("""<a\b[^>]*href="(?:https?://hentaiasmr\.moe)?/(actor|category|tag)/([^"/]+)/?"[^>]*>(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val SUBTITLE_EXT = listOf("vtt", "srt", "lrc")
        private val MEDIA_EXT = listOf("mp3", "m4a", "wav", "flac", "mp4", "m3u8")
        private val META_DESC = Regex("""<meta[^>]+name="description"[^>]+content="([^"]*)"|<meta[^>]+content="([^"]*)"[^>]+name="description""", RegexOption.IGNORE_CASE)
        private val ENTRY_TITLE = Regex("""<h[12]\b[^>]*class="[^"]*entry-title[^"]*"[^>]*>(.*?)</h[12]>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val ENTRY_HEADER = Regex("""class="[^"]*entry-header[^"]*"[^>]*>(.*?)</""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val ANY_LINK = Regex("""<a\b[^>]*href="([^"]+\.html)"[^>]*>""", RegexOption.IGNORE_CASE)
    }

    suspend fun list(query: SiteQuery, sort: String, page: Int): SitePage {
        val url = listUrl(query, sort, page)
        val html = getText(url) ?: return SitePage(emptyList(), false)
        val language = languageOf(sort, query)
        val items = ARTICLE.findAll(html).mapNotNull { parseArticle(it.value, it.groupValues[1], language) }
            .distinctBy { it.key }.toList()
        val maxPage = PAGINATION.find(html)?.groupValues?.get(1)
            ?.let { block -> PAGE_LINK.findAll(block).mapNotNull { it.groupValues[1].ifEmpty { it.groupValues[2] }.toIntOrNull() }.maxOrNull() }
        val hasNext = if (maxPage != null) page < maxPage else items.isNotEmpty() && html.contains("/page/${page + 1}")
        return SitePage(items, hasNext)
    }

    private fun listUrl(query: SiteQuery, sort: String, page: Int): String {
        val paged = if (page > 1) "page/$page/" else ""
        return when {
            // 分类页签：category/<slug>，与插件一致
            sort.startsWith("category/") && query is SiteQuery.Home ->
                "$BASE/$sort/$paged"
            query is SiteQuery.Search && sort.startsWith("category/") ->
                "$BASE/$sort/${paged}?s=${encode(query.text)}"
            query is SiteQuery.Search ->
                "$BASE/${paged}?s=${encode(query.text)}&filter=${sort.removePrefix("sort:")}"
            query is SiteQuery.Term && !sort.startsWith("category/") ->
                "$BASE/${query.path.trim('/')}/$paged?filter=${sort.removePrefix("sort:")}"
            query is SiteQuery.Term ->
                "$BASE/${query.path.trim('/')}/$paged"
            else ->
                "$BASE/$paged?filter=${sort.removePrefix("sort:")}"
        }
    }

    private fun parseArticle(article: String, body: String, language: String? = null): SitePost? {
        val link = LINK_TITLE.find(body)
        val href = link?.groupValues?.get(1)?.ifEmpty { link.groupValues[4] }
            ?: ANY_LINK.find(body)?.groupValues?.get(1) ?: return null
        val title = link?.let { decode(it.groupValues[2].ifEmpty { it.groupValues[3] }) }
            ?.takeIf { it.isNotBlank() }
            ?: ENTRY_HEADER.find(body)?.groupValues?.get(1)?.let { decode(it.replace(Regex("<[^>]+>"), " ")) }
            ?: return null
        if (href.isBlank() || title.isBlank()) return null
        val id = ARTICLE_ID.find(article)?.groupValues?.get(1)
        val slug = href.trimEnd('/').substringAfterLast('/').removeSuffix(".html")
        val cover = IMG.findAll(body).map { it.groupValues[1] }
            .filter { "placeholder" !in it }.firstNotNullOfOrNull(::coverUrl)
        return SitePost(
            key = "hentai:${id ?: slug}",
            url = absolute(href),
            title = title,
            // 列表没有日期，.duration 时长放这里作卡片副标题
            date = DURATION.find(body)?.groupValues?.get(1)?.trim().orEmpty(),
            code = RJ.find(title)?.value?.uppercase()
                ?: slug.takeIf { it.matches(Regex("rj\\d{5,12}", RegexOption.IGNORE_CASE)) }?.uppercase(),
            cv = null,
            circle = null,
            cover = cover,
            adult = true,
            language = language,
        )
    }

    suspend fun detail(post: SitePost): SiteDetail? {
        val html = getText(post.url) ?: return null
        val unescaped = html.replace("\\/", "/")
        val title = ENTRY_TITLE.find(html)?.groupValues?.get(1)?.let { decode(it.replace(Regex("<[^>]+>"), " ")) }
            ?.takeIf { it.isNotBlank() }
            ?: OG_TITLE.find(html)?.let { decode(it.groupValues[1].ifEmpty { it.groupValues[2] }) }
            ?: H1.find(html)?.groupValues?.get(1)?.let { decode(it.replace(Regex("<[^>]+>"), " ")) }
            ?: post.title
        val description = META_DESC.find(html)?.let { decode(it.groupValues[1].ifEmpty { it.groupValues[2] }) }
            ?.takeIf { it.isNotBlank() }
        val streams = parseStreams(unescaped, post)
        val terms = TERM_LINK.findAll(html).mapNotNull { m ->
            val name = decode(m.groupValues[3].replace(Regex("<[^>]+>"), " ")).trim()
            if (name.isEmpty()) null else Triple(m.groupValues[1].lowercase(), name, m.groupValues[2])
        }.distinctBy { it.first to it.third }.toList()
        return SiteDetail(
            title = title,
            code = RJ.find(title)?.value?.uppercase() ?: post.code,
            cover = OG_IMAGE.find(html)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }?.let(::coverUrl)
                ?: IMG.findAll(html).map { it.groupValues[1] }
                    .filter { "placeholder" !in it && (".webp" in it || ".jpg" in it || ".png" in it) }
                    .firstNotNullOfOrNull(::coverUrl)
                ?: post.cover,
            date = PUBLISHED.find(html)?.groupValues?.get(1)?.take(10).orEmpty(),
            circles = emptyList(),
            voices = terms.filter { it.first == "actor" }
                .map { SiteTerm(it.second, SiteQuery.Term("actor/${it.third}", it.second)) },
            illustrators = emptyList(),
            tags = terms.filter { it.first != "actor" }
                .map { SiteTerm(it.second, SiteQuery.Term("${it.first}/${it.third}", it.second)) },
            images = IMG.findAll(html).mapNotNull { coverUrl(it.groupValues[1]) }
                .filter { "placeholder" !in it }.distinct().toList(),
            streams = streams,
            chapters = emptyList(),
            pageUrl = post.url,
            downloadUrl = null,
            description = description,
            language = terms.firstNotNullOfOrNull { (kind, _, slug) ->
                if (kind != "category") null else when (runCatching { java.net.URLDecoder.decode(slug, "UTF-8") }.getOrDefault(slug).lowercase()) {
                    "chinese" -> "中文配音"
                    "中文字幕" -> "中文字幕"
                    else -> null
                }
            } ?: post.language,
        )
    }

    /**
     * playlist.push 多轨：插件做法是同一块里第一个 file 是音轨、其余 file 是字幕（vtt/srt/lrc），
     * 标题取 title 字段；单轨 jwplayer setup 同理。再不行 CDN 直链/探测兜底。
     */
    private suspend fun parseStreams(html: String, post: SitePost): List<SiteStream> {
        val streams = mutableListOf<SiteStream>()
        for (push in PUSH.findAll(html).take(500)) {
            val block = push.groupValues[1]
            val files = FILE_FIELD.findAll(block).map { absolute(it.groupValues[1]) }.toList()
            if (files.isEmpty()) continue
            val title = TITLE_FIELD.find(block)?.groupValues?.get(1)?.let(::decode).orEmpty()
            val source = files.firstOrNull { safeMedia(it, MEDIA_EXT) }
            val caption = files.firstOrNull { safeMedia(it, SUBTITLE_EXT) }
            if (source == null) {
                // 纯字幕块：挂到标题相同或最后一轨
                if (caption != null && streams.isNotEmpty()) {
                    val index = streams.indexOfLast { title.isNotEmpty() && it.label == title }
                        .takeIf { it >= 0 } ?: streams.lastIndex
                    streams[index] = streams[index].copy(
                        subtitleUrl = caption,
                        subtitleName = caption.substringAfterLast('/').substringBefore('?'),
                    )
                }
                continue
            }
            streams += SiteStream(
                title.ifEmpty { "Track ${streams.size + 1}" }, source,
                subtitleUrl = caption,
                subtitleName = caption?.substringAfterLast('/')?.substringBefore('?'),
            )
        }
        if (streams.isNotEmpty()) return streams
        JW_FILE.find(html)?.groupValues?.get(1)?.let(::absolute)
            ?.takeIf { safeMedia(it, MEDIA_EXT) }
            ?.let { return listOf(SiteStream("Track 1", it)) }
        val mp3 = MP3.findAll(html)
            .map { it.value to (it.groupValues[2].toIntOrNull() ?: 0) }
            .distinctBy { it.first }.sortedBy { it.second }
            .map { SiteStream("Track ${it.second}", it.first) }.toList()
        if (mp3.isNotEmpty()) return mp3
        val id = post.key.removePrefix("hentai:").toLongOrNull() ?: return emptyList()
        return probeStreams(id)
    }

    /** 插件 safeMedia：只认 https、无账号/端口、扩展名在白名单内的媒体地址。 */
    private fun safeMedia(url: String, extensions: List<String>): Boolean {
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        if (uri.scheme != "https" || uri.userInfo != null || uri.port != -1 || uri.fragment != null) return false
        return uri.path.substringAfterLast('.', "").lowercase() in extensions
    }

    /** 插件 cover 白名单：本站域名（含子域）与 blogger 图床的 https 地址，其余（广告图）丢弃。 */
    private fun coverUrl(raw: String): String? {
        val url = absolute(raw)
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (uri.scheme != "https" || uri.userInfo != null || uri.port != -1 || uri.fragment != null) return null
        return url.takeIf { host == "hentaiasmr.moe" || host.endsWith(".hentaiasmr.moe") || host == "blogger.googleusercontent.com" }
    }

    /** 插件 voiceLanguageStatus：分类页签/词条是中文配音或中文字幕时给卡片打标记。 */
    private fun languageOf(sort: String, query: SiteQuery): String? {
        val path = when {
            sort.startsWith("category/") -> sort.removePrefix("category/")
            query is SiteQuery.Term -> query.path.trim('/').removePrefix("category/")
            else -> return null
        }
        return when (runCatching { java.net.URLDecoder.decode(path, "UTF-8") }.getOrDefault(path).lowercase()) {
            "chinese" -> "中文配音"
            "中文字幕" -> "中文字幕"
            else -> null
        }
    }

    /** mf/<id>/<n>.mp3 逐轨探测（带 Referer/UA/cookie），404 即止，上限 50 轨。 */
    private suspend fun probeStreams(id: Long): List<SiteStream> = withContext(Dispatchers.IO) {
        val found = mutableListOf<SiteStream>()
        for (n in 1..50) {
            val url = "https://cdn.hentaiasmr.moe/mf/$id/$n.mp3"
            CookieManager.getInstance().getCookie(BASE)
                ?.takeIf { it.contains("cf_clearance=") }?.let { cookie = it }
            val code = runCatching {
                val req = Request.Builder().url(url).head()
                    .header("User-Agent", userAgent())
                    .header("Referer", "$BASE/")
                    .apply { cookie?.let { header("Cookie", it) } }
                    .build()
                http.client(10, 20).newCall(req).execute().use { it.code }
            }.getOrNull()
            if (code == 200 || code == 206) found += SiteStream("Track $n", url) else break
        }
        found
    }

    private suspend fun getText(url: String): String? = withContext(Dispatchers.IO) {
        request(url) { code, body ->
            if (code == 404) return@request null
            if (code !in 200..299) throw JapaneseException("网站返回 $code")
            body
        }
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> request(url: String, parse: (Int, String) -> T?): T? {
        // 可见验证弹窗通过后 cookie 在 WebView 的 CookieManager 里，必须同步过来再重试，
        // 否则重试不带 cf_clearance 又被拦，形成「去验证→跳回来」循环
        CookieManager.getInstance().getCookie(BASE)
            ?.takeIf { it.contains("cf_clearance=") }?.let { cookie = it }
        val first = plain(url, parse)
        if (first !== CHALLENGED) return first as T?
        // Cloudflare 挑战：后台 WebView 过验证拿 cookie，再带 cookie 重试；还不行抛验证异常走可见 WebView
        cookie = try { withTimeout(25_000) { clearance() } } catch (e: TimeoutCancellationException) { null }
            ?: throw JapaneseChallenge(BASE)
        val retry = plain(url, parse)
        if (retry === CHALLENGED) throw JapaneseChallenge(BASE)
        return retry as T?
    }

    private val CHALLENGED = Any()

    private fun <T> plain(url: String, parse: (Int, String) -> T?): Any? {
        val req = Request.Builder().url(url)
            .header("User-Agent", userAgent())
            .header("Accept", "text/html,application/xhtml+xml,application/json")
            .header("Accept-Language", "ja,en;q=0.8,zh;q=0.6")
            .header("Referer", "$BASE/")
            .apply { cookie?.let { header("Cookie", it) } }
            .build()
        return http.client(10, 20).newCall(req).execute().use { response ->
            if (response.code == 403 && response.header("cf-mitigated") == "challenge") return CHALLENGED
            parse(response.code, response.body?.string().orEmpty())
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun clearance(): String? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val web = WebView(context)
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.settings.userAgentString = userAgent()
            // 后台 WebView 不挂在窗口上也要有尺寸，验证 iframe 才有布局、坐标才点得中
            val width = 1080
            val height = 1920
            web.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(height, android.view.View.MeasureSpec.EXACTLY),
            )
            web.layout(0, 0, width, height)
            var clicks = 0
            var polling = false
            fun check() {
                if (!cont.isActive) return
                val c = CookieManager.getInstance().getCookie(BASE)
                // 只认 cf_clearance：验证页标题随语言变（Just a moment/请稍候），
                // 拿标题判定会提前返回空 cookie，重试必被拦
                if (c.orEmpty().contains("cf_clearance=")) {
                    CookieManager.getInstance().flush()
                    cont.resume(c)
                    web.destroy()
                }
            }
            fun poll() {
                if (!cont.isActive || polling) return
                polling = true
                check()
                if (!cont.isActive) return
                // 借鉴 HentaiPark 后台验证：检测 Turnstile token，未出 token 时自动点复选框
                if (clicks < 6) {
                    CloudflareClick.attempt(web) { clicked -> if (clicked) clicks++ }
                }
                web.postDelayed({ polling = false; poll() }, 1_200)
            }
            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, finished: String) {
                    check()
                    view.postDelayed({ poll() }, 800)
                }
            }
            cont.invokeOnCancellation { web.post { web.destroy() } }
            web.loadUrl(BASE)
            web.postDelayed({ poll() }, 1_500)
        }
    }

    private fun absolute(url: String): String = when {
        url.startsWith("http://") || url.startsWith("https://") -> url
        url.startsWith("//") -> "https:$url"
        url.startsWith("/") -> BASE + url
        else -> "$BASE/$url"
    }

    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8")

    private fun decode(text: String): String = text
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#039;", "'").replace("&apos;", "'").replace("&nbsp;", " ")
        .replace(Regex("""&#(\d+);""")) { it.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: it.value }
        .replace(Regex("""\s+"""), " ")
        .trim()
}

/**
 * Cloudflare Turnstile 自动点复选框（借鉴 HentaiPark 后台自动处理站点验证）：
 * JS 找到 challenges.cloudflare.com 的 iframe 位置并检测 cf-turnstile-response token，
 * token 还没出来时用原生触摸事件点 iframe 左侧的复选框（跨域 iframe 里 JS 点不进去）。
 */
object CloudflareClick {
    private const val SCRIPT = """
        (function(){
          var token=document.querySelector('[name="cf-turnstile-response"]');
          if(token&&token.value) return 'token';
          var frames=document.querySelectorAll('iframe[src*="challenges.cloudflare.com"]');
          for(var i=0;i<frames.length;i++){
            var r=frames[i].getBoundingClientRect();
            if(r.width>50&&r.height>30) return [r.left,r.top,r.width,r.height,window.innerWidth].join(',');
          }
          return '';
        })()
    """

    fun attempt(view: WebView, onClicked: (Boolean) -> Unit = {}) {
        view.evaluateJavascript(SCRIPT) { result ->
            val text = result?.trim('"').orEmpty()
            if (text.isEmpty() || text == "token" || text == "null") {
                onClicked(false)
                return@evaluateJavascript
            }
            val parts = text.split(",").mapNotNull { it.toFloatOrNull() }
            if (parts.size < 5 || parts[4] <= 0f) {
                onClicked(false)
                return@evaluateJavascript
            }
            val scale = view.width / parts[4]
            // 复选框在 iframe 左侧约 28 CSS px 处，垂直居中
            val x = (parts[0] + 28f) * scale
            val y = (parts[1] + parts[3] / 2f) * scale
            val now = android.os.SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
            val up = MotionEvent.obtain(now, now + 80, MotionEvent.ACTION_UP, x, y, 0)
            view.dispatchTouchEvent(down)
            view.dispatchTouchEvent(up)
            down.recycle()
            up.recycle()
            onClicked(true)
        }
    }
}
