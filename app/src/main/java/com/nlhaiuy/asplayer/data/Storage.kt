package com.nlhaiuy.asplayer.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.Settings
import java.io.File
import com.nlhaiuy.asplayer.R

/** 直接读取存储所需的权限、存储卷和路径换算。 */
object Storage {
    data class Volume(val name: String, val dir: File)

    private const val EXTERNAL_AUTHORITY = "com.android.externalstorage.documents"

    fun isPath(root: String) = root.startsWith("/")

    /** Android 11 起为“所有文件访问权限”，之前是普通的读取存储权限。 */
    fun hasAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** 打开本应用的授权页；个别系统没有单应用页面时逐级退回。 */
    fun openSettings(context: Context) {
        val own = Uri.parse("package:${context.packageName}")
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= 30) {
                add(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, own))
                add(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
            add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, own))
        }
        intents.firstOrNull { intent ->
            runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }
    }

    // 卷枚举走 StorageManager binder：进程内缓存一份，卷状态变化时回调失效；
    // 启动时由 AppContainer 在 IO 预热，界面组合期只读缓存（审计 23）
    @Volatile private var cachedVolumes: List<Volume>? = null
    @Volatile private var volumeCallbackRegistered = false

    /** 已缓存的卷列表（未预热完为 null），供界面首帧同步取用、不触发 binder。 */
    fun peekVolumes(): List<Volume>? = cachedVolumes

    /** 内部存储在前，之后是存储卡和 U 盘。结果缓存，卷插拔后自动失效重枚举。 */
    fun volumes(context: Context): List<Volume> {
        cachedVolumes?.let { return it }
        synchronized(this) {
            cachedVolumes?.let { return it }
            val result = enumerateVolumes(context)
            // 只有能收到卷变化回调的系统才缓存；旧系统每次现枚举（与旧行为一致）
            if (Build.VERSION.SDK_INT >= 30) {
                registerVolumeCallback(context)
                cachedVolumes = result
            }
            return result
        }
    }

    @androidx.annotation.RequiresApi(30)
    private fun registerVolumeCallback(context: Context) {
        if (volumeCallbackRegistered) return
        volumeCallbackRegistered = true
        val manager = context.applicationContext.getSystemService(StorageManager::class.java)
        manager.registerStorageVolumeCallback(
            { it.run() },
            object : StorageManager.StorageVolumeCallback() {
                override fun onStateChanged(volume: android.os.storage.StorageVolume) {
                    cachedVolumes = null
                }
            },
        )
    }

    private fun enumerateVolumes(context: Context): List<Volume> {
        val found = if (Build.VERSION.SDK_INT >= 30) {
            context.getSystemService(StorageManager::class.java).storageVolumes
                .sortedByDescending { it.isPrimary }
                .mapNotNull { volume ->
                    val dir = volume.directory ?: return@mapNotNull null
                    Volume(if (volume.isPrimary) context.getString(R.string.storage_dir_1) else volume.getDescription(context), dir)
                }
        } else {
            context.getExternalFilesDirs(null).filterNotNull().mapIndexed { index, files ->
                val dir = File(files.path.substringBefore("/Android/data"))
                Volume(if (index == 0) context.getString(R.string.storage_dir_1) else dir.name, dir)
            }
        }
        // 兜底只在卷枚举全空时（审计 63：getExternalStorageDirectory 已 deprecated，
        // 现行系统走上面 StorageManager 分支，这里仅作最后手段）
        @Suppress("DEPRECATION")
        val fallback = listOf(Volume(context.getString(R.string.storage_dir_1), Environment.getExternalStorageDirectory()))
        return found.ifEmpty { fallback }
    }

    /** 根目录或文件地址对应的绝对路径；第三方文件提供方的地址没有对应路径。 */
    fun pathOf(address: String): String? {
        if (isPath(address)) return address
        val uri = Uri.parse(address)
        if (uri.scheme == "file") return uri.path
        if (uri.authority != EXTERNAL_AUTHORITY) return null
        val id = runCatching { DocumentsContract.getDocumentId(uri) }
            .recoverCatching { DocumentsContract.getTreeDocumentId(uri) }
            .getOrNull() ?: return null
        val volume = id.substringBefore(':')
        val relative = id.substringAfter(':', "").trim('/')
        // primary 卷根路径（审计 63）：本函数无 Context 拿不到 StorageManager，
        // getExternalStorageDirectory 虽 deprecated 仍返回当前用户 primary 卷根
        // （多用户下随用户变，写死 emulated/0 会错），保留并标注。
        @Suppress("DEPRECATION")
        val primaryRoot = Environment.getExternalStorageDirectory().path
        val base = if (volume == "primary") primaryRoot else "/storage/$volume"
        return if (relative.isEmpty()) base else "$base/$relative"
    }

    /** 把卷的挂载路径换成可读名称。 */
    fun display(path: String, volumes: List<Volume>): String {
        val volume = volumes.firstOrNull { path == it.dir.path || path.startsWith("${it.dir.path}/") }
            ?: return path
        return volume.name + path.removePrefix(volume.dir.path)
    }
}
