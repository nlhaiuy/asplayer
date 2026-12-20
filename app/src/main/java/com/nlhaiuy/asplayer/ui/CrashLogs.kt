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

/** 设置页「诊断」一节：崩溃日志列表/详情、复制、分享、清空。 */
@Composable
internal fun CrashLogSection(
    debugEnabled: Boolean,
    onDebugEnabledChange: (Boolean) -> Unit,
    hudEnabled: Boolean,
    onHudEnabledChange: (Boolean) -> Unit,
    sharedStrategy: Int = 0,
    onSharedStrategyChange: (Int) -> Unit = {},
) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val logs = remember(tick) { CrashLog.logs(context) }
    var showList by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<File?>(null) }

    Section("诊断") {
        SettingRow(
            "崩溃日志",
            detail = if (logs.isEmpty()) "暂无" else "最近 ${logs.size} 次",
            onClick = { showList = true },
        )
        DebugLogRows(debugEnabled, onDebugEnabledChange)
        SwitchRow(
            "上滑测试工具",
            hudEnabled,
            detail = "显示滑动位移读数",
        ) { v -> onHudEnabledChange(v) }
        SettingRow(
            "共享元素策略",
            detail = when (sharedStrategy) {
                1 -> "1 点过的卡常驻注册"
                2 -> "2 当前页常驻，非当前页关闭"
                3 -> "3 无延迟挂载"
                else -> "0 当前：延迟挂载+全页启用"
            },
            onClick = { onSharedStrategyChange((sharedStrategy + 1) % 4) },
        )
    }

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
                TextButton({ showList = false }, ButtonDefaults.shapes()) { Text("关闭") }
            },
        )
    }

    detail?.let { file ->
        val text = remember(file) { runCatching { file.readText() }.getOrDefault("日志读取失败") }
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
    var show by remember { mutableStateOf(CrashLog.hasUnseen(context)) }
    if (!show) return
    AlertDialog(
        onDismissRequest = {
            CrashLog.markSeen(context)
            show = false
        },
        title = { Text("上次崩溃了") },
        text = { Text("崩溃原因已记录到日志，可以在设置里查看、复制或分享。") },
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
private fun clipForShare(text: String): String =
    if (text.length <= SHARE_LIMIT) text
    else text.take(SHARE_HEAD) + "\n……（中间省略，完整内容见下载目录）\n" + text.takeLast(SHARE_LIMIT - SHARE_HEAD)

private fun shareCrashLog(context: Context, text: String) = shareLog(context, text, "崩溃日志")

private fun shareLog(context: Context, text: String, kind: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "asplayer $kind")
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "分享$kind"))
}

/**
 * 设置页「诊断」一节的调试日志部分：开关（默认关，DataStore 持久化）+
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
        detail = remember(tick, show) {
            val size = DebugLog.sizeBytes()
            if (size == 0L) "暂无" else "约 ${size / 1024} KB"
        },
        onClick = { show = true },
    )
    if (show) {
        val text = remember(tick) { DebugLog.read().ifBlank { "暂无记录" } }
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
                TextButton({ show = false }, ButtonDefaults.shapes()) { Text("关闭") }
            },
        )
    }
}
