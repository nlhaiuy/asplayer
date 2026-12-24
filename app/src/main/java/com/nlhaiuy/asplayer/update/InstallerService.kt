package com.nlhaiuy.asplayer.update

import android.os.Build
import android.os.ParcelFileDescriptor
import com.nlhaiuy.asplayer.BuildConfig
import kotlin.system.exitProcess

/** 运行在 Shizuku 提供的 shell 进程中。 */
class InstallerService : IInstaller.Stub() {
    override fun destroy() {
        exitProcess(0)
    }

    override fun grantPermissions(userId: Int): String {
        // 包名固定，只能给本应用授权
        val app = BuildConfig.APPLICATION_ID
        val user = userId.toString()
        val commands = mutableListOf(
            com.nlhaiuy.asplayer.R.string.perm_overlay to listOf("appops", "set", "--user", user, app, "SYSTEM_ALERT_WINDOW", "allow"),
            com.nlhaiuy.asplayer.R.string.perm_install to listOf("appops", "set", "--user", user, app, "REQUEST_INSTALL_PACKAGES", "allow"),
            com.nlhaiuy.asplayer.R.string.perm_background to listOf("dumpsys", "deviceidle", "whitelist", "+$app"),
        )
        if (Build.VERSION.SDK_INT >= 33) {
            commands += com.nlhaiuy.asplayer.R.string.perm_notification to listOf("pm", "grant", "--user", user, app, "android.permission.POST_NOTIFICATIONS")
        }
        commands += com.nlhaiuy.asplayer.R.string.perm_files to if (Build.VERSION.SDK_INT >= 30) {
            listOf("appops", "set", "--user", user, "--uid", app, "MANAGE_EXTERNAL_STORAGE", "allow")
        } else {
            listOf("pm", "grant", "--user", user, app, "android.permission.READ_EXTERNAL_STORAGE")
        }
        // 跨进程只回资源 id 列表（逗号分隔），显示文案由主进程解析
        return commands.filterNot { (_, command) -> succeeds(command) }.joinToString(",") { it.first.toString() }
    }

    private fun succeeds(command: List<String>): Boolean = try {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        process.inputStream.bufferedReader().readText()
        process.waitFor() == 0
    } catch (e: Exception) {
        false
    }

    override fun install(apk: ParcelFileDescriptor, size: Long): String = try {
        // 经标准输入传入安装包：shell 无法直接读取应用私有目录
        val process = ProcessBuilder("pm", "install", "-r", "-S", size.toString())
            .redirectErrorStream(true)
            .start()
        ParcelFileDescriptor.AutoCloseInputStream(apk).use { input ->
            process.outputStream.use { input.copyTo(it) }
        }
        val output = process.inputStream.bufferedReader().readText().trim()
        process.waitFor()
        output
    } catch (e: Exception) {
        "Failure: ${e.message}"
    }
}
