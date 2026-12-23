package com.nlhaiuy.asplayer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.diagnostics.CrashLog
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 设置诊断二级页的行：崩溃日志列表/详情、复制、分享、清空。 */
@Composable
internal fun CrashLogSection(
    debugEnabled: Boolean,
    onDebugEnabledChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    // 组合期不读文件（审计 53）：IO 线程 produceState 灌入，未到先按暂无显示
    val logs by produceState(emptyList<File>(), tick) {
        value = withContext(Dispatchers.IO) { CrashLog.logs(context) }
    }
    var showList by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<File?>(null) }

    SettingRow(
        "崩溃日志",
        // 位置明示（审计 64）：应用内一份完整版，下载目录一份脱敏副本
        detail = if (logs.isEmpty()) "暂无" else "${logs.size} 次 · 脱敏副本在下载/asplayer",
        onClick = { showList = true },
    )
    DebugLogRows(debugEnabled, onDebugEnabledChange)

    if (showList) {
        AlertDialog(
            onDismissRequest = { showList = false },
            title = { Text("崩溃日志") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (logs.isEmpty()) {
                        Text("暂无崩溃记录", style = MaterialTheme.typography.bodyMedium)
                    }
                    logs.forEach { file ->
                        Text(
                            CrashLog.label(file),
                            Modifier.fillMaxWidth()
                                .clickable { detail = file }
                                .padding(vertical = 12.dp),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            },
            confirmButton = {
                if (logs.isNotEmpty()) {
                    TextButton({
                        CrashLog.clear(context)
                        tick++
                        showList = false
                    }, ButtonDefaults.shapes()) { Text("清空") }
                }
            },
            dismissButton = {
                TextButton({ showList = false }, ButtonDefaults.shapes()) { Text(UiStrings.CLOSE) }
            },
        )
    }

    detail?.let { file ->
        val text by produceState("加载中…", file) {
            value = withContext(Dispatchers.IO) {
                runCatching { file.readText() }.getOrDefault("日志读取失败")
            }
        }
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text(CrashLog.label(file)) },
            text = {
                Text(
                    text,
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )
            },
            confirmButton = {
                TextButton({ shareCrashLog(context, text) }, ButtonDefaults.shapes()) { Text("分享") }
            },
            dismissButton = {
                TextButton({
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("崩溃日志", text))
                }, ButtonDefaults.shapes()) { Text("复制") }
            },
        )
    }
}

/** 启动时若有没看过的崩溃日志，提示一次；点「查看」跳设置页。 */
@Composable
internal fun CrashLogPrompt(onView: () -> Unit) {
    val context = LocalContext.current
    // 未看标记的读取也走 IO（审计 53），查到才弹，不在组合期碰文件
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (withContext(Dispatchers.IO) { CrashLog.hasUnseen(context) }) show = true
    }
    if (!show) return
    AlertDialog(
        onDismissRequest = {
            CrashLog.markSeen(context)
            show = false
        },
        title = { Text("上次崩溃了") },
        text = { Text("已记录崩溃日志，可查看、复制或分享。") },
        confirmButton = {
            TextButton({
                CrashLog.markSeen(context)
                show = false
                onView()
            }, ButtonDefaults.shapes()) { Text("查看日志") }
        },
        dismissButton = {
            TextButton({
                CrashLog.markSeen(context)
                show = false
            }, ButtonDefaults.shapes()) { Text("知道了") }
        },
    )
}

/** 分享走 Intent 文本，过长会超出 Binder 事务上限。 */
private const val SHARE_LIMIT = 100_000
private const val SHARE_HEAD = 4_000

/** 过长时保留开头的摘要和最新的事件。 */
internal fun clipForShare(text: String): String =
    if (text.length <= SHARE_LIMIT) text
    else text.take(SHARE_HEAD) + "\n……（中间省略，完整内容见下载目录）\n" + text.takeLast(SHARE_LIMIT - SHARE_HEAD)

private fun shareCrashLog(context: Context, text: String) = shareLog(context, text, "崩溃日志")

private fun shareLog(context: Context, text: String, kind: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "asplayer $kind")
        // 所有日志分享统一裁剪（审计 3）：原文可超 Binder 事务上限
        putExtra(Intent.EXTRA_TEXT, clipForShare(text))
    }
    context.startActivity(Intent.createChooser(intent, "分享$kind"))
}

/**
 * 诊断二级页的调试日志行：开关（默认关，DataStore 持久化）+
 * 查看/复制/分享/清空。与崩溃日志分开存，互不混。
 */
@Composable
internal fun DebugLogRows(enabled: Boolean, onEnabledChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var show by remember { mutableStateOf(false) }
    SwitchRow(
        "调试日志",
        enabled,
        detail = "排查问题时开启",
    ) { v ->
        onEnabledChange(v)
        tick++
    }
    SettingRow(
        "查看调试日志",
        detail = produceState("暂无", tick, show) {
            val size = withContext(Dispatchers.IO) { DebugLog.sizeBytes() }
            value = if (size == 0L) "暂无" else "约 ${size / 1024} KB"
        }.value,
        onClick = { show = true },
    )
    if (show) {
        val text by produceState("加载中…", tick) {
            value = withContext(Dispatchers.IO) { DebugLog.read().ifBlank { "暂无记录" } }
        }
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text("调试日志") },
            text = {
                Text(
                    text,
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )
            },
            confirmButton = {
                TextButton({ shareLog(context, text, "调试日志") }, ButtonDefaults.shapes()) { Text("分享") }
            },
            dismissButton = {
                TextButton({
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("调试日志", text))
                }, ButtonDefaults.shapes()) { Text("复制") }
                TextButton({
                    DebugLog.clear()
                    tick++
                    show = false
                }, ButtonDefaults.shapes()) { Text("清空") }
                TextButton({ show = false }, ButtonDefaults.shapes()) { Text(UiStrings.CLOSE) }
            },
        )
    }
}
