package com.nlhaiuy.asplayer.update

import android.app.NotificationManager
import android.os.PowerManager
import android.provider.Settings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.nlhaiuy.asplayer.BuildConfig
import com.nlhaiuy.asplayer.data.Storage
import com.nlhaiuy.asplayer.core.Files
import com.nlhaiuy.asplayer.data.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.File

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Downloading(val progress: Float) : UpdateState
    data class Ready(val name: String, val apk: File) : UpdateState
    data object Installing : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** 匿名访问 GitHub 接口有限流，切回前台时最短隔这么久才再查。 */
private const val PERMISSION_REQUEST = 1001

/**
 * 自动模式下静默下载；有 Shizuku 权限时，等应用进入后台且没有播放再安装，避免打断使用。
 */
class UpdateManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val store: Store,
    private val isPlaying: () -> Boolean,
) {
    var state by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set
    var auto by mutableStateOf(store.autoUpdate)
        private set
    var shizuku by mutableStateOf(ShizukuState.UNAVAILABLE)
        private set
    /** 悬浮窗、通知、安装、后台、文件访问权限是否都已具备。 */
    var allGranted by mutableStateOf(hasAllPermissions())
        private set
    var prompt by mutableStateOf(false)

    private var checkJob: Job? = null
    private var backgroundInstall: Job? = null
    private var grantJob: Job? = null
    var grantResult by mutableStateOf<String?>(null)
        private set

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, result ->
        shizuku = if (result == PackageManager.PERMISSION_GRANTED) ShizukuState.READY
        else ShizukuState.NEEDS_PERMISSION
        onShizukuChanged()
    }
    private val binderListener = Shizuku.OnBinderReceivedListener {
        shizuku = ShizukuInstaller.state()
        onShizukuChanged()
    }
    private val deadListener = Shizuku.OnBinderDeadListener { shizuku = ShizukuState.UNAVAILABLE }

    init {
        Shizuku.addRequestPermissionResultListener(permissionListener)
        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(deadListener)
        restorePending()
    }

    /** 上次下好但没装上的安装包（进程被杀等），启动时直接提示安装。 */
    private fun restorePending() {
        if (!auto) return
        scope.launch {
            val (name, apk) = withContext(Dispatchers.IO) { ReleaseClient.pending(context) } ?: return@launch
            if (state == UpdateState.Idle) {
                state = UpdateState.Ready(name, apk)
                prompt = true
            }
        }
    }

    fun release() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeBinderDeadListener(deadListener)
    }

    fun updateAuto(value: Boolean) {
        auto = value
        store.autoUpdate = value
        if (!value) backgroundInstall?.cancel()
    }

    fun requestShizuku() {
        runCatching { Shizuku.requestPermission(PERMISSION_REQUEST) }
    }

    private var askedShizuku = false
    private var autoGranted = false

    /** Shizuku 可用时自动申请并授权；每次启动只自动尝试一次，失败的项目可在设置里手动再试。 */
    private fun onShizukuChanged() {
        when {
            shizuku == ShizukuState.NEEDS_PERMISSION && !askedShizuku && !allGranted -> {
                askedShizuku = true
                requestShizuku()
            }
            shizuku == ShizukuState.READY && !allGranted && !autoGranted -> {
                autoGranted = true
                grantPermissions()
            }
        }
    }

    private fun hasAllPermissions(): Boolean =
        Settings.canDrawOverlays(context) &&
            context.getSystemService(NotificationManager::class.java).areNotificationsEnabled() &&
            context.packageManager.canRequestPackageInstalls() &&
            Storage.hasAccess(context) &&
            context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    fun grantPermissions() {
        if (grantJob?.isActive == true) return
        grantJob = scope.launch {
            grantResult = "授权中…"
            grantResult = try {
                val failed = ShizukuInstaller.grantPermissions(context)
                // 部分项目被系统限制时也不自动重试，可用按钮手动再试
                store.permissionsGranted = true
                if (failed.isEmpty()) "已授权" else "未能授权：$failed"
            } catch (e: TimeoutCancellationException) {
                "授权超时"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "授权失败"
            }
            allGranted = hasAllPermissions()
        }
    }

    fun onForeground() {
        backgroundInstall?.cancel()
        shizuku = ShizukuInstaller.state()
        allGranted = hasAllPermissions()
        onShizukuChanged()
        // 每次打开软件都检查，没有间隔限制（正在检查或安装时 check 会自行跳过）
        if (auto && BuildConfig.VERSION_CODE > 100) check(manual = false)
    }

    fun onBackground() {
        val ready = state as? UpdateState.Ready ?: return
        if (!auto) return
        backgroundInstall?.cancel()
        backgroundInstall = scope.launch {
            // 短暂离开（如选择文件夹）不安装
            delay(30_000)
            if (!isPlaying() && ShizukuInstaller.state() == ShizukuState.READY) install(ready)
        }
    }

    fun check(manual: Boolean) {
        if (checkJob?.isActive == true || state is UpdateState.Installing) return
        checkJob = scope.launch {
            if (!manual) delay(1_000)
            val previous = state
            // 自动检查时保留已下好的安装包状态，避免提示框闪掉
            val pending = (previous as? UpdateState.Ready)?.takeIf { !manual }
            if (pending == null) state = UpdateState.Checking
            try {
                val release = withContext(Dispatchers.IO) { ReleaseClient.latest() }
                store.lastUpdateCheck = System.currentTimeMillis()
                if (release == null || release.versionCode <= BuildConfig.VERSION_CODE) {
                    state = UpdateState.UpToDate
                    return@launch
                }
                val pendingCode = pending?.let { Files.apkVersionCode(it.apk.name) }
                if (pendingCode != null && release.versionCode <= pendingCode) return@launch
                state = UpdateState.Downloading(0f)
                val apk = withContext(Dispatchers.IO) {
                    ReleaseClient.download(context, release) { progress ->
                        scope.launch {
                            if (state is UpdateState.Downloading) state = UpdateState.Downloading(progress)
                        }
                    }
                }
                val ready = UpdateState.Ready(release.name, apk)
                state = ready
                val silent = ShizukuInstaller.state() == ShizukuState.READY
                when {
                    // 没有静默安装权限，或手动检查时正在播放，需要用户确认
                    !silent || (manual && isPlaying()) -> prompt = true
                    manual -> install(ready)
                    // 自动检查：没在播放就直接装；正在播放则等播放停下，或应用退到后台后再装
                    !isPlaying() -> install(ready)
                    else -> installWhenIdle(ready)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 自动检查失败保持安静
                state = if (manual) UpdateState.Failed(e.message ?: "网络错误") else previous
            }
        }
    }

    private var idleInstall: Job? = null

    /** 正在播放时不打断：每隔几秒看一次，一旦停下就安装，最多等半小时。 */
    private fun installWhenIdle(ready: UpdateState.Ready) {
        idleInstall?.cancel()
        idleInstall = scope.launch {
            repeat(180) {
                delay(10_000)
                if (!auto || state !is UpdateState.Ready) return@launch
                if (!isPlaying()) {
                    install(ready)
                    return@launch
                }
            }
        }
    }

    fun installNow() {
        val ready = state as? UpdateState.Ready ?: return
        prompt = false
        scope.launch { install(ready) }
    }

    private suspend fun install(ready: UpdateState.Ready) {
        if (ShizukuInstaller.state() != ShizukuState.READY) {
            openSystemInstaller(ready.apk)
            return
        }
        state = UpdateState.Installing
        val result = try {
            ShizukuInstaller.install(context, ready.apk)
        } catch (e: Exception) {
            "Failure: ${e.message}"
        }
        state = if (result.contains("Success")) UpdateState.Idle else UpdateState.Failed("安装失败：$result")
    }

    private fun openSystemInstaller(apk: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        }.onFailure { state = UpdateState.Failed("无法打开系统安装器") }
    }
}
