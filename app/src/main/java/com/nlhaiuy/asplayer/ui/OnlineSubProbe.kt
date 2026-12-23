package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.core.Json
import com.nlhaiuy.asplayer.core.list
import com.nlhaiuy.asplayer.core.obj
import com.nlhaiuy.asplayer.core.str
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 临时探针（只在测试版显示，正式接入在线字幕源时整文件删除）：
 * 验证油猴脚本「ASMR Online 字幕补充」作者服务器 one.10071008.xyz
 * 能否被 asplayer 从本机网络直接拉取。Muse 侧请求被 Cloudflare 拦截，
 * 只能在真机上验。只读状态与索引结构，不下载、不导入任何字幕。
 */
object OnlineSubProbeRules {
    const val BASE_URL = "https://one.10071008.xyz/"
    const val INDEX_URL = BASE_URL + "api/index.json"

    data class Source(val key: String, val label: String, val dir: String, val ids: List<String>)

    data class Index(val version: String, val updatedAt: String, val sources: List<Source>)

    /** 解析脚本索引 {version, updatedAt, sources:[{key,label,dir,ids}]}；结构不对返回 null。 */
    fun parseIndex(text: String): Index? {
        val root = runCatching { Json.parse(text).obj() }.getOrNull() ?: return null
        val sources = root["sources"].list().mapNotNull { raw ->
            val item = raw.obj() ?: return@mapNotNull null
            val dir = item.str("dir") ?: return@mapNotNull null
            Source(
                key = item.str("key") ?: "",
                label = item.str("label") ?: "",
                dir = dir,
                ids = item["ids"].list().filterIsInstance<String>(),
            )
        }
        if (sources.isEmpty()) return null
        return Index(
            version = root["version"]?.toString() ?: "",
            updatedAt = root["updatedAt"]?.toString() ?: "",
            sources = sources,
        )
    }

    /** 单部字幕 zip 地址，与脚本 pkgUrl 一致：BASE + dir + id + ".zip"。 */
    fun zipUrl(dir: String, id: String): String = BASE_URL + dir + id + ".zip"

    /** 拦截页只摘标题片段判断类型，不整段 dump。 */
    fun titleOf(html: String): String? =
        Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)
            ?.replace(Regex("<[^>]+>"), " ")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.take(120)

    fun describeIndex(index: Index): List<String> = buildList {
        add("  version=${index.version} updatedAt=${index.updatedAt}")
        index.sources.forEach { source ->
            add("  source key=${source.key} label=${source.label} dir=${source.dir} ids=${source.ids.size}")
        }
    }
}

private data class ProbeVariant(val name: String, val headers: Map<String, String>)

private val probeVariants = listOf(
    // 变体1：不设任何头，OkHttp 默认 UA，无 Referer/Origin
    ProbeVariant("变体1 默认UA", emptyMap()),
    // 变体2：浏览器 UA + asmr.one 的 Referer/Origin，模拟脚本在网页里的请求
    ProbeVariant(
        "变体2 浏览器UA+Referer/Origin",
        mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 16; MEIZU 20 Pro) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36",
            "Referer" to "https://asmr.one/",
            "Origin" to "https://asmr.one",
        ),
    ),
)

private fun probeClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .callTimeout(30, TimeUnit.SECONDS)
    .build()

/** 最多读 [cap] 字节，防索引异常膨胀把内存吃满。 */
private fun InputStream.readCapped(cap: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (out.size() < cap) {
        val read = read(buffer, 0, minOf(buffer.size, cap - out.size()))
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

private data class IndexAttempt(val variant: ProbeVariant, val index: OnlineSubProbeRules.Index?)

/** 依次跑两个索引变体，任一成功再用同组请求头验一部 zip 的状态与魔数。 */
private suspend fun runOnlineSubProbe(onLine: (String) -> Unit) {
    val client = probeClient()
    var success: IndexAttempt? = null
    for (variant in probeVariants) {
        onLine("【${variant.name}】GET ${OnlineSubProbeRules.INDEX_URL}")
        val index = try {
            val request = Request.Builder().url(OnlineSubProbeRules.INDEX_URL).apply {
                variant.headers.forEach { (name, value) -> header(name, value) }
            }.build()
            client.newCall(request).execute().use { response ->
                val body = response.body
                val bytes = body?.byteStream()?.readCapped(8 * 1024 * 1024) ?: ByteArray(0)
                onLine(
                    "  HTTP ${response.code} Content-Type=${body?.contentType()} " +
                        "字节=${bytes.size}",
                )
                val text = bytes.toString(Charsets.UTF_8)
                val parsed = if (response.isSuccessful) OnlineSubProbeRules.parseIndex(text) else null
                if (parsed != null) {
                    OnlineSubProbeRules.describeIndex(parsed).forEach(onLine)
                } else {
                    val title = OnlineSubProbeRules.titleOf(text)
                    onLine("  索引未解析" + (title?.let { "，页面标题：$it" } ?: "，响应开头：${text.take(80).replace("\n", " ")}"))
                }
                parsed
            }
        } catch (e: Exception) {
            onLine("  失败 ${e.javaClass.simpleName}: ${e.message}")
            null
        }
        if (index != null && success == null) success = IndexAttempt(variant, index)
    }

    val hit = success
    if (hit == null) {
        onLine("结论：两个变体索引都未拉到。")
        return
    }
    val source = hit.index.sources.firstOrNull { it.ids.isNotEmpty() }
    val id = source?.ids?.firstOrNull()
    if (source == null || id == null) {
        onLine("结论：索引可拉，但没有可验的作品 id。")
        return
    }
    val url = OnlineSubProbeRules.zipUrl(source.dir, id)
    onLine("【zip 验证】${hit.variant.name} GET $url")
    try {
        val request = Request.Builder().url(url).apply {
            hit.variant.headers.forEach { (name, value) -> header(name, value) }
        }.build()
        client.newCall(request).execute().use { response ->
            val body = response.body
            val head = body?.byteStream()?.readCapped(4) ?: ByteArray(0)
            val magic = head.joinToString(" ") { "%02X".format(it) }
            val isZip = head.size >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
            onLine(
                "  HTTP ${response.code} Content-Type=${body?.contentType()} " +
                    "Content-Length=${body?.contentLength()} 前4字节=$magic" +
                    if (isZip) "（PK，zip）" else "（非 PK）",
            )
            if (!response.isSuccessful) {
                val text = body?.byteStream()?.readCapped(64 * 1024)?.toString(Charsets.UTF_8) ?: ""
                OnlineSubProbeRules.titleOf(text)?.let { onLine("  页面标题：$it") }
            }
        }
    } catch (e: Exception) {
        onLine("  失败 ${e.javaClass.simpleName}: ${e.message}")
    }
    onLine("结论：索引可拉（${hit.variant.name}），zip 结果见上。")
}

/** 字幕包页入口行（仅测试版由调用方显示）；点按弹窗跑探针，结果可复制。 */
@Composable
internal fun OnlineSubProbeRow() {
    var open by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val copy = rememberCopier()
    SettingRow(
        "在线字幕源探针",
        detail = "验证 one.10071008.xyz 能否直连（临时，测试版）",
        onClick = {
            open = true
            running = true
            result = "探针运行中…"
            job = scope.launch {
                val lines = mutableListOf<String>()
                withContext(Dispatchers.IO) {
                    runOnlineSubProbe { line ->
                        synchronized(lines) { lines += line }
                        result = synchronized(lines) { lines.joinToString("\n") }
                    }
                }
                running = false
            }
        },
    )
    if (open) {
        AlertDialog(
            onDismissRequest = {
                job?.cancel()
                running = false
                open = false
            },
            title = { Text("在线字幕源探针") },
            text = {
                Text(
                    result,
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )
            },
            confirmButton = {
                TextButton({ copy(result) }, ButtonDefaults.shapes(), enabled = !running) { Text("复制结果") }
            },
            dismissButton = {
                TextButton({
                    job?.cancel()
                    running = false
                    open = false
                }, ButtonDefaults.shapes()) { Text("关闭") }
            },
        )
    }
}
