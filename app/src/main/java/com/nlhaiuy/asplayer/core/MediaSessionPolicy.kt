package com.nlhaiuy.asplayer.core

/**
 * MediaSession 控制器授权判定（审计 22，纯逻辑可测）。
 *
 * Media3 官方语义：[ControllerInfo.isTrusted] 为真当且仅当控制器与本应用同 uid、
 * 是系统（SYSTEM_UID）或持有 MEDIA_CONTENT_CONTROL（蓝牙/车机/助手等）。
 * 策略：
 * - 连接：只接受 trusted 控制器（本应用、系统通知/媒体控件、蓝牙、车机）；
 *   普通第三方应用直接拒绝，不给它播放控制面。
 * - 自定义命令（收藏改账号数据、悬浮歌词）：只接受本应用与系统 uid，
 *   蓝牙/车机等 trusted 但非本应用/系统的控制器不授予、也不执行。
 * - onAddMediaItems 的 URI：本应用/系统可用本地与网络地址（队列恢复靠它）；
 *   其余 trusted 控制器只许 https，不许借播放器读本地文件。
 */
object MediaSessionPolicy {

    const val SYSTEM_UID = 1000

    data class Controller(
        val packageName: String,
        val uid: Int,
        val isTrusted: Boolean,
        val isPackageNameVerified: Boolean,
    )

    fun isOwnOrSystem(controller: Controller, ownPackage: String, ownUid: Int): Boolean =
        controller.uid == ownUid ||
            controller.uid == SYSTEM_UID ||
            (controller.packageName == ownPackage && controller.isPackageNameVerified)

    /** 是否接受连接（拒绝普通第三方应用）。 */
    fun acceptConnection(controller: Controller, ownPackage: String, ownUid: Int): Boolean =
        controller.isTrusted || isOwnOrSystem(controller, ownPackage, ownUid)

    /** 是否授予/执行自定义命令（收藏、悬浮歌词）。 */
    fun allowCustomCommand(controller: Controller, ownPackage: String, ownUid: Int): Boolean =
        isOwnOrSystem(controller, ownPackage, ownUid)

    /** onAddMediaItems 里单个 mediaId/URI 是否允许交给播放器。 */
    fun allowMediaUri(
        controller: Controller,
        ownPackage: String,
        ownUid: Int,
        uri: String,
    ): Boolean {
        val scheme = uri.substringBefore(':', "").lowercase()
        if (scheme.isEmpty() || scheme == uri.lowercase()) return false
        return if (isOwnOrSystem(controller, ownPackage, ownUid)) {
            scheme in setOf("file", "content", "https", "http", "android.resource")
        } else {
            scheme == "https"
        }
    }
}
