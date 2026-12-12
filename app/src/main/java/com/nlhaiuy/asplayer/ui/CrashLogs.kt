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
import java.io.File

/** 设置页「诊断」一节：崩溃日志列表/详情、复制、分享、清空。 */
@Composable
internal fun CrashLogSection() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val logs = remember(tick) { CrashLog.logs(context) }
    var showList by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<File?>(null) }

    Section("诊断") {
        SettingRow(
            "崩溃日志",
            detail = if (logs.isEmpty()) "暂无崩溃记录" else "最近 ${logs.size} 次，点开查看",
            onClick = { showList = true },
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

private fun shareCrashLog(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "asplayer 崩溃日志")
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "分享崩溃日志"))
}
