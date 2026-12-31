package com.tetherlut.app.video

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Foreground service giữ tiến trình sống khi đang dựng video (tắt màn hình / app ở nền). Hiện tiến độ có nút "Hủy"
 * (kết quả báo bằng [notifyResult]). Thông báo bị từ chối không làm sập: việc dựng vẫn chạy.
 */
class VideoService : Service() {
    private var job: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastPostAt = 0L
    private var lastPct = -1

    // Đọc/ghi trên Main: onStartCommand chạy trên Main, bộ theo dõi trạng thái cũng chạy trên Main (xem onStartCommand).
    // @Volatile phòng khi sau này có chỗ đọc từ luồng khác: luôn thấy startId mới nhất.
    @Volatile private var latestStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        val app = application as? TetherApp
        if (app == null) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_CANCEL) {
            app.video.cancel()
            // Dịch vụ rảnh (không có việc đang chạy) thì dừng, không để lại dịch vụ started vô ích.
            if (app.video.state.value !is VideoState.Running) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        lastPct = -1
        lastPostAt = 0L
        ensureChannel(this)
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                progressNotification(VideoNotifLogic.text(VideoProgress.Preparing(0, 1)), 0),
                if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } catch (e: Exception) {
            // Không được phép chạy foreground: dừng dịch vụ (tránh ForegroundServiceDidNotStartInTime);
            // việc dựng vẫn chạy trong controller khi app đang hiện. Chưa giữ wake lock ở nhánh này.
            app.log("Dựng video: không vào được foreground: ${e.javaClass.simpleName}")
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        acquireWakeLock(app)
        if (job?.isActive != true) {
            // Dispatchers.Main: onState (kiểm tra "lại Running?" + job = null + stopSelfResult) chạy liền một mạch trên
            // cùng luồng với onStartCommand, nên một lần start mới không thể chen vào giữa lúc kiểm tra và lúc dừng.
            job = app.scope.launch(Dispatchers.Main) {
                try {
                    app.video.state.collect { st -> if (!onState(app, st)) throw CancellationException("done") }
                } catch (e: CancellationException) {
                    // kết thúc bình thường hoặc dịch vụ bị hủy
                }
            }
        }
        return START_NOT_STICKY
    }

    /** API 35: dịch vụ chạy quá giới hạn thời gian của loại foreground. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        (application as? TetherApp)?.let {
            it.log("Dựng video: hết thời gian foreground, hủy")
            it.video.cancel()
        }
        stopSelfResult(latestStartId)
    }

    override fun onDestroy() {
        job?.cancel()
        job = null
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
        } catch (e: Exception) {
            (application as? TetherApp)?.log("Dựng video: nhả wake lock lỗi: ${e.javaClass.simpleName}")
        }
        wakeLock = null
        super.onDestroy()
    }

    /** @return true khi còn theo dõi tiếp. */
    private fun onState(app: TetherApp, st: VideoState): Boolean {
        if (st is VideoState.Running) {
            val pct = VideoNotifLogic.percent(st.progress)
            val now = System.currentTimeMillis()
            if (lastPct < 0 || VideoNotifLogic.shouldPost(lastPostAt, now, lastPct, pct)) {
                lastPostAt = now
                lastPct = pct
                notifySafe(this, NOTIFICATION_ID, progressNotification(VideoNotifLogic.text(st.progress), pct))
            }
            return true
        }
        // Một việc mới đã nhận ca: đừng gỡ foreground / dừng dịch vụ của nó, cứ theo dõi tiếp.
        if (app.video.state.value is VideoState.Running) return true
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Bỏ tham chiếu trước khi dừng: coroutine còn đang kết thúc thì job vẫn isActive, một onStartCommand tới sau
        // sẽ tưởng đã có bộ theo dõi và không chạy lại (việc mới mất thông báo tiến độ, dịch vụ không tự dừng).
        job = null
        stopSelfResult(latestStartId)
        return false
    }

    private fun acquireWakeLock(app: TetherApp) {
        if (wakeLock?.isHeld == true) return
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tetherlut:video").apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (e: Exception) {
            app.log("Dựng video: không giữ được wake lock: ${e.javaClass.simpleName}")
        }
    }

    private fun progressNotification(text: String, pct: Int): Notification {
        val cancel = PendingIntent.getService(
            this,
            2,
            Intent(this, VideoService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(getString(R.string.video_notif_title))
            .setContentText(text)
            .setProgress(100, pct, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openIntent(this))
            .addAction(0, getString(R.string.video_notif_cancel), cancel)
            .build()
    }

    companion object {
        private const val ACTION_CANCEL = "com.tetherlut.app.video.CANCEL"
        private const val CHANNEL_ID = "video"
        private const val NOTIFICATION_ID = 9
        internal const val DONE_NOTIFICATION_ID = 10
        private const val WAKE_LOCK_TIMEOUT_MS = 30 * 60 * 1000L

        /**
         * Báo video đã xong hoặc bị lỗi (hủy thì không báo). Không đi qua bộ theo dõi của dịch vụ: video sau bắt đầu ngay thì
         * dịch vụ chỉ còn thấy "đang dựng", và khi dịch vụ không vào được foreground vẫn phải báo.
         */
        fun notifyResult(context: Context, st: VideoState) {
            val title = when (st) {
                is VideoState.Done -> R.string.video_notif_done
                is VideoState.Failed -> R.string.video_notif_failed
                else -> return
            }
            ensureChannel(context)
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(context.getString(title))
                .setAutoCancel(true)
                .setContentIntent(openIntent(context))
                .build()
            notifySafe(context, DONE_NOTIFICATION_ID, n)
        }

        private fun notifySafe(context: Context, id: Int, n: Notification) {
            try {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(id, n)
            } catch (e: Exception) {
                (context.applicationContext as? TetherApp)?.log("Dựng video: không đăng được thông báo: ${e.javaClass.simpleName}")
            }
        }

        private fun ensureChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.video_channel_name), NotificationManager.IMPORTANCE_LOW),
            )
        }

        private fun openIntent(context: Context): PendingIntent? =
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                PendingIntent.getActivity(context, 1, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            }

        /** Bật dịch vụ; không ném (không được phép chạy nền → ghi log, việc dựng vẫn chạy khi app hiện). */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, VideoService::class.java))
            } catch (e: Exception) {
                (context.applicationContext as? TetherApp)?.log("Dựng video: không khởi động được dịch vụ: ${e.javaClass.simpleName}")
            }
        }
    }
}
