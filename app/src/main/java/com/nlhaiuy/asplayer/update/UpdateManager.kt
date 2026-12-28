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
import com.nlhaiuy.asplayer.R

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

/** 启动初始化延迟（自选数值）：首帧后 3 秒再注册监听/恢复待装。 */
private const val STARTUP_DEFER_MS = 3_000L

/**
 * 自动模式下静默下载；有 Shizuku 权限时，等应用进入后台且没有播放再安装，避免打断使用。
 */
class UpdateManager(
    private val releaseClient: ReleaseClient,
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

    private val notifier = UpdateNotifier(context)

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

    @Volatile private var initialized = false

    init {
        // 冷启动治本：清残留通知/Shizuku 监听/待装恢复延迟到首帧后，
        // 不在首帧构造链里付 binder 与权限查询成本。onForeground 在冷启动
        // 首帧即到，只登记待办不提前初始化，延迟到期统一执行
        scope.launch {
            delay(STARTUP_DEFER_MS)
            ensureInitialized()
            if (foregroundPending) {
                foregroundPending = false
                onForeground()
            }
        }
    }

    /** 冷启动延迟期内到过前台：初始化后补跑一次 onForeground。 */
    @Volatile private var foregroundPending = false

    private fun ensureInitialized() {
        if (initialized) return
        initialized = true
        // 进程被杀时下载通知可能残留粘住，启动先清掉，流程中再按需发
        notifier.clear()
        Shizuku.addRequestPermissionResultListener(permissionListener)
        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(deadListener)
        restorePending()
    }

    /** 上次下好但没装上的安装包（进程被杀等），启动时直接提示安装。 */
    private fun restorePending() {
        if (!auto) return
        scope.launch {
            val (name, apk) = withContext(Dispatchers.IO) { releaseClient.pending(context) } ?: return@launch
            if (state == UpdateState.Idle) {
                state = UpdateState.Ready(name, apk)
                prompt = true
                notifier.ready(name)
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
        ensureInitialized()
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
        ensureInitialized()
        if (grantJob?.isActive == true) return
        grantJob = scope.launch {
            grantResult = context.getString(R.string.update_manager_grant_permissions_1)
            grantResult = try {
                val failed = ShizukuInstaller.grantPermissions(context)
                // 部分项目被系统限制时也不自动重试，可用按钮手动再试
                store.permissionsGranted = true
                if (failed.isEmpty()) context.getString(R.string.folder_picker_button_4) else context.getString(R.string.update_manager_failed_1, failed.split(",").mapNotNull { it.toIntOrNull() }.joinToString("、") { context.getString(it) })
            } catch (e: TimeoutCancellationException) {
                context.getString(R.string.update_manager_failed_2)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                context.getString(R.string.update_manager_failed_3)
            }
            allGranted = hasAllPermissions()
        }
    }

    fun onForeground() {
        if (!initialized) {
            foregroundPending = true
            return
        }
        ensureInitialized()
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
        // 手动检查是用户显式动作，立即初始化不吃冷启动延迟
        if (manual) ensureInitialized()
        if (checkJob?.isActive == true || state is UpdateState.Installing) return
        checkJob = scope.launch {
            if (!manual) delay(1_000)
            val previous = state
            // 自动检查时保留已下好的安装包状态，避免提示框闪掉
            val pending = (previous as? UpdateState.Ready)?.takeIf { !manual }
            if (pending == null) state = UpdateState.Checking
            try {
                val release = withContext(Dispatchers.IO) { releaseClient.latest() }
                store.lastUpdateCheck = System.currentTimeMillis()
                if (release == null || release.versionCode <= BuildConfig.VERSION_CODE) {
                    state = UpdateState.UpToDate
                    return@launch
                }
                val pendingCode = pending?.let { Files.apkVersionCode(it.apk.name) }
                if (pendingCode != null && release.versionCode <= pendingCode) return@launch
                state = UpdateState.Downloading(0f)
                notifier.downloading(release.name, 0f)
                val apk = withContext(Dispatchers.IO) {
                    releaseClient.download(context, release) { progress ->
                        // 进度回调已按整百分比节流，通知同频更新
                        notifier.downloading(release.name, progress)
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
                    !silent || (manual && isPlaying()) -> {
                        prompt = true
                        notifier.ready(ready.name)
                    }
                    manual -> install(ready)
                    // 自动检查：没在播放就直接装；正在播放则弹窗让用户确认
                    !isPlaying() -> install(ready)
                    else -> {
                        prompt = true
                        notifier.ready(ready.name)
                    }
                }
            } catch (e: CancellationException) {
                notifier.clear()
                throw e
            } catch (e: Exception) {
                // 自动检查失败保持安静：只撤下载通知，不发失败通知
                if (manual) {
                    val message = e.message ?: context.getString(R.string.site_browse_user_at_edit_1)
                    state = UpdateState.Failed(message)
                    notifier.failed(message)
                } else {
                    state = previous
                    notifier.clear()
                }
            }
        }
    }

    fun installNow() {
        ensureInitialized()
        val ready = state as? UpdateState.Ready ?: return
        prompt = false
        scope.launch { install(ready) }
    }

    private suspend fun install(ready: UpdateState.Ready) {
        notifier.clear()
        // 安装前复验签名指纹/包名/版本（审计 54）：不过不装，删包并明确提示
        val valid = withContext(Dispatchers.IO) {
            releaseClient.isValidForInstall(context, ready.apk)
        }
        if (!valid) {
            ready.apk.delete()
            val message = context.getString(R.string.update_manager_valid_1)
            state = UpdateState.Failed(message)
            notifier.failed(message)
            return
        }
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
        if (result.contains("Success")) {
            state = UpdateState.Idle
        } else {
            val message = context.getString(R.string.update_manager_result_1, result)
            state = UpdateState.Failed(message)
            notifier.failed(message)
        }
    }

    private fun openSystemInstaller(apk: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        }.onFailure {
            val message = context.getString(R.string.update_manager_uri_1)
            state = UpdateState.Failed(message)
            notifier.failed(message)
        }
    }
}
