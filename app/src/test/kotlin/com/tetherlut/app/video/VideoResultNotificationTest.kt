package com.tetherlut.app.video

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.tetherlut.R
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.VideoClip
import com.tetherlut.edit.video.VideoStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Thông báo "xong" / "lỗi" đăng thẳng từ kết quả, không cần dịch vụ đang chạy. */
@RunWith(RobolectricTestRunner::class)
class VideoResultNotificationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val shadow = shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
    private val clip = VideoClip("v", 1L, "a.mp4", 15_000, VideoStyle.NHE_NHANG, emptyList(), false, false, SavedInfo("u", "", 1L))

    private fun title() = shadow.getNotification(VideoService.DONE_NOTIFICATION_ID)?.extras?.getString(Notification.EXTRA_TITLE)

    @Test fun doneAndFailedArePosted() {
        VideoService.notifyResult(context, VideoState.Done("s", clip, 0))
        assertEquals(context.getString(R.string.video_notif_done), title())
        VideoService.notifyResult(context, VideoState.Failed("X"))
        assertEquals(context.getString(R.string.video_notif_failed), title())
    }

    @Test fun cancelAndProgressAreNot() {
        VideoService.notifyResult(context, VideoState.Cancelled)
        VideoService.notifyResult(context, VideoState.Running(VideoProgress.Saving))
        VideoService.notifyResult(context, VideoState.Idle)
        assertNull(title())
    }
}
