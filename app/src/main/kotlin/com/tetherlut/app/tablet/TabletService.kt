package com.tetherlut.app.tablet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Foreground service loại `connectedDevice` giữ máy chủ màn khách chạy khi app ở nền / tắt màn hình.
 * Dừng khi thợ bấm Tắt, khi [TabletController] báo không có máy tính bảng quá lâu, hoặc khi tiến trình chết.
 * Từ chối cấp thông báo (POST_NOTIFICATIONS) không làm sập: dịch vụ vẫn chạy, chỉ không thấy thông báo.
 */
class TabletService : Service() {
    private var job: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? TetherApp
        if (intent?.action == ACTION_STOP || app == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException, SecurityException, ...
            app.log("Màn khách: không vào được foreground: ${e.javaClass.simpleName}")
            app.tablet.reportFailure(getString(R.string.tablet_start_failed))
            stopSelf()
            return START_NOT_STICKY
        }
        acquireWakeLock(app)
        if (job?.isActive != true) {
            job = app.scope.launch {
                try {
                    app.tablet.run { stopSelf() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    app.log("Màn khách: dịch vụ dừng do lỗi: ${e.javaClass.simpleName}")
                    app.tablet.reportFailure(getString(R.string.tablet_start_failed))
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        job?.cancel()
        job = null
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
        } catch (e: Exception) {
            (application as? TetherApp)?.log("Màn khách: nhả wake lock lỗi: ${e.javaClass.simpleName}")
        }
        wakeLock = null
        super.onDestroy()
    }

    private fun acquireWakeLock(app: TetherApp) {
        if (wakeLock?.isHeld == true) return
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tetherlut:tablet").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            app.log("Màn khách: không giữ được wake lock: ${e.javaClass.simpleName}")
        }
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.tablet_channel_name), NotificationManager.IMPORTANCE_LOW),
        )
        val stop = PendingIntent.getService(
            this,
            0,
            Intent(this, TabletService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 1, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setContentTitle(getString(R.string.tablet_notif_title))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(open)
            .addAction(0, getString(R.string.tablet_notif_stop), stop)
            .build()
    }

    companion object {
        private const val ACTION_STOP = "com.tetherlut.app.tablet.STOP"
        private const val CHANNEL_ID = "tablet"
        private const val NOTIFICATION_ID = 8

        /** Bật dịch vụ; không ném (không được phép chạy nền → ghi trạng thái lỗi). */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, TabletService::class.java))
            } catch (e: Exception) {
                val app = context.applicationContext as? TetherApp
                app?.log("Màn khách: không khởi động được dịch vụ: ${e.javaClass.simpleName}")
                app?.tablet?.reportFailure(context.getString(R.string.tablet_start_failed))
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, TabletService::class.java))
            } catch (e: Exception) {
                (context.applicationContext as? TetherApp)?.log("Màn khách: lỗi tắt dịch vụ: ${e.javaClass.simpleName}")
            }
        }
    }
}
