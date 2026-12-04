package com.nlhaiuy.asplayer.update

import android.os.ParcelFileDescriptor
import kotlin.system.exitProcess

/** 运行在 Shizuku 提供的 shell 进程中。 */
class InstallerService : IInstaller.Stub() {
    override fun destroy() {
        exitProcess(0)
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
