package com.tetherlut.app.video

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Một lần dựng video tại một thời điểm cho cả app; trạng thái cho UI và dịch vụ nền. */
class VideoController(
    private val scope: CoroutineScope,
    private val runner: suspend (VideoRequest, File, (VideoProgress) -> Unit) -> VideoState.Done,
    private val cache: VideoCache,
    private val onRunning: (Boolean) -> Unit,
    private val log: (String) -> Unit,
    /**
     * Gọi đúng một lần cho mỗi video dựng xong, lỗi hay hủy, trước khi [state] đổi. [state] chỉ giữ giá trị mới nhất: video
     * sau bắt đầu ngay thì người theo dõi có thể không thấy kết quả của video trước.
     */
    private val onResult: (VideoState) -> Unit = {},
) {
    private val _state = MutableStateFlow<VideoState>(VideoState.Idle)
    val state: StateFlow<VideoState> = _state.asStateFlow()
    private var job: Job? = null
    private val lock = Any()

    /** false khi đang dựng một video khác. */
    fun start(req: VideoRequest): Boolean =
        startWork(VideoProgress.Preparing(0, req.keys.size)) { dir, progress -> runner(req, dir, progress) }

    /** Chạy một việc dựng video bất kỳ (video từ ảnh, phim từ clip); [work] nhận thư mục tạm riêng, xong là xóa. */
    fun startWork(first: VideoProgress, work: suspend (File, (VideoProgress) -> Unit) -> VideoState.Done): Boolean {
        synchronized(lock) {
            if (_state.value is VideoState.Running) return false
            _state.value = VideoState.Running(first)
            runSafely { onRunning(true) }
            job = scope.launch(start = CoroutineStart.ATOMIC) { run(work) }
            return true
        }
    }

    fun cancel() {
        val j = synchronized(lock) {
            // Đang lưu vào thư viện/Buổi: không hủy nữa, kết quả sẽ là Done.
            if ((_state.value as? VideoState.Running)?.progress == VideoProgress.Saving) return
            job
        }
        j?.cancel()
    }

    fun acknowledge() {
        synchronized(lock) {
            val s = _state.value
            if (s is VideoState.Done || s is VideoState.Failed || s is VideoState.Cancelled) _state.value = VideoState.Idle
        }
    }

    private suspend fun run(work: suspend (File, (VideoProgress) -> Unit) -> VideoState.Done) {
        val dir = cache.newJobDir()
        var result: VideoState = VideoState.Cancelled
        try {
            val done = work(dir) { p ->
                _state.value = VideoState.Running(p)
            }
            result = done
        } catch (e: CancellationException) {
            result = VideoState.Cancelled
        } catch (e: VideoError) {
            log("Dựng video: lỗi: ${e.messageVi}")
            result = VideoState.Failed(e.messageVi)
        } catch (e: Throwable) {
            log("Dựng video: lỗi ${e.javaClass.simpleName}")
            result = VideoState.Failed("Không dựng được video, xem log")
        } finally {
            withContext(NonCancellable) {
                runSafely { dir.deleteRecursively() }
                runSafely { onResult(result) }
                _state.value = result
                runSafely { onRunning(false) }
            }
        }
    }

    private inline fun runSafely(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            log("Dựng video: ${e.javaClass.simpleName}")
        }
    }
}
