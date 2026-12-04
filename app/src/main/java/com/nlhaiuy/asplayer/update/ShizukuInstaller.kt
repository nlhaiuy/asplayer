package com.nlhaiuy.asplayer.update

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import com.nlhaiuy.asplayer.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku
import java.io.File

enum class ShizukuState { UNAVAILABLE, NEEDS_PERMISSION, READY }

object ShizukuInstaller {
    fun state(): ShizukuState = runCatching {
        when {
            !Shizuku.pingBinder() || Shizuku.isPreV11() -> ShizukuState.UNAVAILABLE
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> ShizukuState.READY
            else -> ShizukuState.NEEDS_PERMISSION
        }
    }.getOrDefault(ShizukuState.UNAVAILABLE)

    // 安装和授权共用一个用户服务，串行使用避免相互解绑
    private val mutex = Mutex()

    private suspend fun <T> withService(context: Context, block: (IInstaller) -> T): T = mutex.withLock {
        val args = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, InstallerService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("installer")
            .version(BuildConfig.VERSION_CODE)
        val binder = CompletableDeferred<IBinder>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                if (service != null) binder.complete(service)
            }

            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        Shizuku.bindUserService(args, connection)
        try {
            val service = IInstaller.Stub.asInterface(withTimeout(15_000) { binder.await() })
            withContext(Dispatchers.IO) { block(service) }
        } finally {
            runCatching { Shizuku.unbindUserService(args, connection, true) }
        }
    }

    /** 成功时应用进程会被系统结束；返回即表示结果文本。 */
    suspend fun install(context: Context, apk: File): String = withService(context) { service ->
        ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY).use {
            service.install(it, apk.length())
        }
    }

    /** 返回未能授予的项目，空字符串表示全部成功。 */
    suspend fun grantPermissions(context: Context): String =
        withService(context) { it.grantPermissions(Process.myUid() / 100_000) }
}
