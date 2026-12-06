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
            "悬浮窗" to listOf("appops", "set", "--user", user, app, "SYSTEM_ALERT_WINDOW", "allow"),
            "安装应用" to listOf("appops", "set", "--user", user, app, "REQUEST_INSTALL_PACKAGES", "allow"),
            "后台运行" to listOf("dumpsys", "deviceidle", "whitelist", "+$app"),
        )
        if (Build.VERSION.SDK_INT >= 33) {
            commands += "通知" to listOf("pm", "grant", "--user", user, app, "android.permission.POST_NOTIFICATIONS")
        }
        commands += "文件访问" to if (Build.VERSION.SDK_INT >= 30) {
            listOf("appops", "set", "--user", user, "--uid", app, "MANAGE_EXTERNAL_STORAGE", "allow")
        } else {
            listOf("pm", "grant", "--user", user, app, "android.permission.READ_EXTERNAL_STORAGE")
        }
        return commands.filterNot { (_, command) -> succeeds(command) }.joinToString("、") { it.first }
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
