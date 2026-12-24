package com.nlhaiuy.asplayer.update

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.nlhaiuy.asplayer.MainActivity
import com.nlhaiuy.asplayer.R

/** 下载进度百分比（纯逻辑）：钳在 0..100，通知与状态栏芯片共用。 */
internal fun updatePercent(progress: Float): Int =
    (progress * 100).toInt().coerceIn(0, 100)

/**
 * 软件更新通知（同一条通知随流程替换形态）：
 * - 下载中：ProgressStyle 进度样式 + 请求 Live Updates 提升
 *   （ongoing 进行中活动，状态栏芯片显示百分比；Android 16 以下
 *   ProgressStyle 自动回退普通样式，靠 Builder.setProgress 显示经典进度条）。
 * - 已下载待确认 / 失败：BigTextStyle 普通通知，可划掉，不请求提升
 *   （不是进行中活动，强行 ongoing 会粘住不符合官方标准）。
 * 点击统一打开应用，安装确认仍走应用内弹窗。
 */
class UpdateNotifier(context: Context) {
    private val appContext = context.applicationContext
    private val manager = NotificationManagerCompat.from(appContext)

    fun downloading(version: String, progress: Float) {
        val percent = updatePercent(progress)
        val style = NotificationCompat.ProgressStyle()
            .setProgress(percent)
            .setProgressTrackerIcon(
                IconCompat.createWithResource(appContext, R.drawable.ic_download_rounded_fill1)
            )
        post(
            base()
                .setContentTitle(appContext.getString(R.string.update_notif_downloading_title))
                .setContentText(
                    appContext.getString(R.string.update_notif_downloading_text, version, percent)
                )
                .setStyle(style)
                // Android 16 以下 ProgressStyle 回退普通样式，经典进度条靠这一行；
                // 16+ 时样式内的进度覆盖此值，不冲突。
                .setProgress(100, percent, false)
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setRequestPromotedOngoing(true)
                .setShortCriticalText("$percent%")
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .build()
        )
    }

    fun ready(version: String) {
        val text = appContext.getString(R.string.update_notif_ready_text)
        post(
            base()
                .setContentTitle(appContext.getString(R.string.update_ready_1, version))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .addAction(
                    R.drawable.ic_download_rounded_fill1,
                    appContext.getString(R.string.update_ready_4),
                    openAppIntent(),
                )
                .build()
        )
    }

    fun failed(message: String) {
        post(
            base()
                .setContentTitle(appContext.getString(R.string.update_notif_failed_title))
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .build()
        )
    }

    fun clear() {
        manager.cancel(NOTIFICATION_ID)
    }

    private fun base(): NotificationCompat.Builder =
        NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download_rounded_fill1)
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        return PendingIntent.getActivity(
            appContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    // 通知权限由用户在系统设置控制：未授权直接不发，不申请、不报错。
    @SuppressLint("MissingPermission")
    private fun post(notification: Notification) {
        if (!manager.areNotificationsEnabled()) return
        ensureChannel()
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            appContext.getString(R.string.update_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = appContext.getString(R.string.update_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private companion object {
        const val CHANNEL_ID = "updates"
        const val NOTIFICATION_ID = 2001
    }
}
