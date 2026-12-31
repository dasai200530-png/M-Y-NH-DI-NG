package com.tetherlut.app.video

import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.VideoClip
import com.tetherlut.edit.video.VideoStyle
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VideoControllerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val job = Job()
    private val scope = CoroutineScope(job + Dispatchers.Default)
    private val gate = CompletableDeferred<Unit>()
    private var outcome: (() -> VideoState.Done)? = null
    private val running = ArrayList<Boolean>()

    @Volatile private var seenDir: File? = null

    private val req = VideoRequest("s", listOf("p:1", "p:2", "p:3"), VideoStyle.NHE_NHANG, 15_000, null, false)
    private val clip = VideoClip("v", 1L, "a.mp4", 15_000, VideoStyle.NHE_NHANG, emptyList(), false, false, SavedInfo("u", "", 1L))

    private fun runningSnapshot() = synchronized(running) { running.toList() }

    private fun controller() = VideoController(
        scope,
        { _, dir, _ ->
            seenDir = dir
            File(dir, "f").writeText("x")
            gate.await()
            (outcome ?: { VideoState.Done("s", clip, 0) })()
        },
        VideoCache(File(tmp.root, "video")),
        { synchronized(running) { running.add(it) } },
        {},
    )

    @After fun stop() = job.cancel()

    private suspend fun VideoController.await(pred: (VideoState) -> Boolean) = withTimeout(5000) { state.first(pred) }

    @Test fun startRunsAndRefusesSecond() = runBlocking {
        val c = controller()
        assertTrue(c.start(req))
        assertTrue(c.state.value is VideoState.Running)
        assertFalse(c.start(req))
        assertEquals(listOf(true), runningSnapshot())
        gate.complete(Unit)
        c.await { it is VideoState.Done }
        Unit
    }

    /** Phim từ clip dùng chung một chỗ chạy với video từ ảnh: không bao giờ dựng hai cái cùng lúc. */
    @Test fun filmAndPhotoVideoShareOneSlot() = runBlocking {
        val c = controller()
        assertTrue(c.startWork(VideoProgress.Encoding(0f, wholeJob = true)) { _, progress ->
            progress(VideoProgress.Encoding(0.5f, wholeJob = true))
            gate.await()
            throw VideoError("Thiếu clip")
        })
        assertFalse(c.start(req))
        c.await { (it as? VideoState.Running)?.progress == VideoProgress.Encoding(0.5f, wholeJob = true) }
        gate.complete(Unit)
        assertEquals("Thiếu clip", (c.await { it is VideoState.Failed } as VideoState.Failed).messageVi)
    }

    @Test fun cancelCleansUp() = runBlocking {
        val c = controller()
        c.start(req)
        withTimeout(5000) { while (seenDir == null) delay(10) }
        c.cancel()
        c.await { it is VideoState.Cancelled }
        withTimeout(5000) { while (runningSnapshot().size < 2) delay(10) }
        assertFalse(seenDir!!.exists())
        assertEquals(listOf(true, false), runningSnapshot())
    }

    @Test fun cancelDuringSavingIsIgnored() = runBlocking {
        val c = VideoController(
            scope,
            { _, _, progress ->
                progress(VideoProgress.Saving)
                gate.await()
                VideoState.Done("s", clip, 0)
            },
            VideoCache(File(tmp.root, "video")),
            {},
            {},
        )
        c.start(req)
        c.await { it == VideoState.Running(VideoProgress.Saving) }
        c.cancel()
        gate.complete(Unit)
        assertEquals(VideoState.Done("s", clip, 0), c.await { it is VideoState.Done || it is VideoState.Cancelled })
    }

    /** Video sau bắt đầu ngay khi video trước xong: người theo dõi state có thể lỡ, onResult thì không. */
    @Test fun everyResultIsReportedOnce() = runBlocking {
        val seen = java.util.Collections.synchronizedList(ArrayList<VideoState>())
        var k = 0
        val c = VideoController(
            scope,
            { _, _, _ -> if (++k == 2) throw VideoError("X") else VideoState.Done("s$k", clip, 0) },
            VideoCache(File(tmp.root, "video")),
            {},
            {},
            onResult = { seen.add(it) },
        )
        for (i in 1..3) {
            withTimeout(5000) { while (!c.start(req)) delay(1) }
        }
        withTimeout(5000) { while (seen.size < 3) delay(1) }
        delay(50)
        assertEquals(listOf(VideoState.Done("s1", clip, 0), VideoState.Failed("X"), VideoState.Done("s3", clip, 0)), seen.toList())
    }

    @Test fun videoErrorMessage() = runBlocking {
        outcome = { throw VideoError("X") }
        val c = controller()
        c.start(req)
        gate.complete(Unit)
        assertEquals(VideoState.Failed("X"), c.await { it is VideoState.Failed })
    }

    @Test fun otherErrorGeneric() = runBlocking {
        outcome = { throw IllegalStateException("boom") }
        val c = controller()
        c.start(req)
        gate.complete(Unit)
        assertEquals(VideoState.Failed("Không dựng được video, xem log"), c.await { it is VideoState.Failed })
    }

    @Test fun acknowledgeThenStartAgain() = runBlocking {
        val c = controller()
        c.start(req)
        gate.complete(Unit)
        val done = c.await { it is VideoState.Done }
        assertEquals(VideoState.Done("s", clip, 0), done)
        c.acknowledge()
        assertEquals(VideoState.Idle, c.state.value)
        assertTrue(c.start(req))
    }
}
