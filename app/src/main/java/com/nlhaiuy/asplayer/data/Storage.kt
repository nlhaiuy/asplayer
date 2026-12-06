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

    /** 内部存储在前，之后是存储卡和 U 盘。 */
    fun volumes(context: Context): List<Volume> {
        val found = if (Build.VERSION.SDK_INT >= 30) {
            context.getSystemService(StorageManager::class.java).storageVolumes
                .sortedByDescending { it.isPrimary }
                .mapNotNull { volume ->
                    val dir = volume.directory ?: return@mapNotNull null
                    Volume(if (volume.isPrimary) "内部存储" else volume.getDescription(context), dir)
                }
        } else {
            context.getExternalFilesDirs(null).filterNotNull().mapIndexed { index, files ->
                val dir = File(files.path.substringBefore("/Android/data"))
                Volume(if (index == 0) "内部存储" else dir.name, dir)
            }
        }
        return found.ifEmpty { listOf(Volume("内部存储", Environment.getExternalStorageDirectory())) }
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
        val base = if (volume == "primary") Environment.getExternalStorageDirectory().path else "/storage/$volume"
        return if (relative.isEmpty()) base else "$base/$relative"
    }

    /** 把卷的挂载路径换成可读名称。 */
    fun display(path: String, volumes: List<Volume>): String {
        val volume = volumes.firstOrNull { path == it.dir.path || path.startsWith("${it.dir.path}/") }
            ?: return path
        return volume.name + path.removePrefix(volume.dir.path)
    }
}
