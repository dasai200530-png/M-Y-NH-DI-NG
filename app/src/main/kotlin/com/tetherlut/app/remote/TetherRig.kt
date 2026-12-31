package com.tetherlut.app.remote

import com.tetherlut.app.camera.CameraHub
import com.tetherlut.app.camera.StoredShot
import com.tetherlut.edit.remote.ShotKind
import com.tetherlut.ptp.CameraLook
import com.tetherlut.ptp.CameraState
import com.tetherlut.ptp.PtpException
import com.tetherlut.ptp.RemoteControl
import com.tetherlut.ptp.RemoteListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Máy ảnh cắm cáp vào điện thoại này, bấm máy và xem khung hình qua [CameraHub]. Ảnh đi đường nhận ảnh thường (vào buổi,
 * tự gắn combo); clip nằm trong thẻ máy ảnh. Mọi hàm gọi trên main thread, [scope] cũng chạy ở main thread.
 */
class TetherRig(
    private val hub: CameraHub,
    private val events: CameraEvents,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit,
) : LiveRig {
    private var started = false
    private var closed = false
    private var look: CameraLook? = null
    private var unsupported: String? = null

    @Volatile
    private var frameAt = 0L
    private var readyAt = 0L
    private var waiting: Job? = null

    /** Đồng hồ quay của app: máy ảnh chỉ báo có đang quay hay không. */
    private var clip: Job? = null
    private var clipStart = 0L

    @Volatile
    private var lastFrame: ByteArray? = null

    private val listener = object : RemoteListener {
        override fun onFrame(jpeg: ByteArray) {
            lastFrame = jpeg
            frameAt = System.nanoTime()
            events.onCameraFrame(jpeg)
        }

        override fun onLook(look: CameraLook) {
            scope.launch { if (started) onLooked(look) }
        }

        override fun onUnsupported(brand: String) {
            scope.launch {
                unsupported = brand
                tell()
            }
        }
    }

    private var watching = false

    /** Không làm ở init: lúc đó người nghe [events] còn chưa dựng xong. */
    private fun watch() {
        if (watching) return
        watching = true
        events.onStatus { it.copy(external = true) }
        scope.launch { hub.state.collect { onState(it) } }
        scope.launch { hub.problem.collect { tell() } }
        scope.launch { hub.stored.collect { onStored(it) } }
        scope.launch {
            // Câu "chưa có khung hình" phải tự hiện sau vài giây, không chờ máy ảnh đổi trạng thái.
            while (true) {
                delay(1_000)
                if (look != null) tell()
            }
        }
    }

    override fun start() {
        if (closed || started) return
        started = true
        watch()
        hub.startRemote(listener)
        tell()
    }

    /** App bị che: thôi lấy khung hình. Máy ảnh đang quay vẫn quay tiếp. */
    override fun stop() {
        if (!started) return
        started = false
        hub.stopRemote(listener)
        lost()
        tell()
    }

    override fun close() {
        if (closed) return
        closed = true
        // Rời màn này là hết chỗ bấm dừng từ xa, nên dừng luôn như khi quay bằng camera điện thoại.
        if (clip != null) hub.remote { it.record(false) }
        stop()
    }

    private fun onState(s: CameraState) {
        if (s !is CameraState.Connected && s !is CameraState.Receiving) {
            unsupported = null
            lost()
            if (clip != null) {
                clip?.cancel()
                clip = null
                events.onRecorded(null, "", 0, 0)
                events.onProblem("Mất cáp khi đang quay. Máy ảnh có thể vẫn đang quay, dừng trên máy ảnh.")
            }
        }
        tell()
    }

    private fun lost() {
        look = null
        waiting?.cancel()
        waiting = null
        events.onStatus { it.copy(ready = false, busy = false) }
    }

    private fun onLooked(now: CameraLook) {
        if (look == null) readyAt = System.nanoTime()
        look = now
        events.onStatus { it.copy(ready = true, cameraBattery = now.battery) }
        // Kể cả khi bấm nút quay ngay trên thân máy.
        when (now.recording) {
            true -> clipRunning()
            false -> clipEnded()
            null -> Unit
        }
        tell()
    }

    /** Câu hướng dẫn hiện trên cả hai điện thoại; null khi mọi thứ ổn. */
    private fun tell() {
        val s = hub.state.value
        val note = when {
            unsupported != null -> "Chưa điều khiển được máy $unsupported từ xa. Máy vẫn nhận ảnh bình thường ở màn Chụp."
            // Màn này không có nút Thử lại như màn Chụp.
            s is CameraState.Error -> if ("cắm lại" in s.messageVi) s.messageVi else "${s.messageVi}\nRút cáp rồi cắm lại."
            s is CameraState.Connecting -> "Đang kết nối máy ảnh…"
            s is CameraState.Disconnected -> hub.problem.value ?: "Chưa thấy máy ảnh. Bật máy ảnh và cắm cáp OTG nối nó với điện thoại đi kèm."
            look == null -> "Đang mở khung hình máy ảnh…"
            System.nanoTime() - maxOf(frameAt, readyAt) > NO_FRAME_NS -> look?.problemVi ?: "Máy ảnh chưa gửi khung hình. Vẫn chụp và quay được."
            else -> null
        }
        events.onStatus { if (it.note == note) it else it.copy(note = note) }
    }

    /** Gửi lệnh; [refused] chạy ở main thread khi máy ảnh không nhận. */
    private fun command(refused: () -> Unit, block: (RemoteControl) -> Unit) {
        val sent = started && hub.remote { control ->
            try {
                block(control)
            } catch (e: PtpException) {
                log("Máy ảnh từ xa: bị từ chối: ${e.message}")
                scope.launch { refused() }
            }
        }
        if (!sent) refused()
    }

    // --- Lệnh ---

    override fun setMode(mode: ShotKind) = events.onStatus { it.copy(mode = mode) }

    override fun flip() = Unit

    override fun zoom(ratio: Float) = Unit

    override fun torch(on: Boolean) = Unit

    /** Máy ảnh tự chọn điểm nét theo Focus Area đang đặt; điểm chạm chỉ có nghĩa là "lấy nét đi". */
    override fun focus(x: Float, y: Float) {
        if (clip == null) command({ }) { it.focus() }
    }

    override fun takePhoto() {
        if (look?.movieDial == true) {
            events.onProblem("Bánh xe trên máy ảnh đang ở Movie. Vặn sang P, A, S, M hoặc Auto rồi chụp.")
            return events.onPhoto(null)
        }
        val cardOnly = look?.cardOnly == true
        // Đặt giờ chờ trước khi gửi lệnh: lệnh bị từ chối ngay thì photoFailed còn hủy được nó.
        if (!cardOnly) awaitPhoto(PHOTO_WAIT_MS, noPhotoVi())
        command({ photoFailed("Máy ảnh không nhận lệnh chụp") }) { control ->
            val focused = control.shoot()
            scope.launch {
                if (cardOnly) {
                    events.onProblem("Đã chụp, ảnh chỉ nằm trong thẻ. Đặt Still Img. Save Dest. = PC+Camera để xem ngay.")
                    events.onPhoto(null)
                } else if (!focused && waiting != null) {
                    awaitPhoto(UNFOCUSED_WAIT_MS, "Máy ảnh chưa lấy được nét nên chưa chụp. Chạm khung hình để lấy nét rồi bấm lại.")
                }
            }
        }
    }

    private fun noPhotoVi(): String = "Chưa thấy ảnh từ máy ảnh. " + when ((hub.state.value as? CameraState.Connected)?.brand) {
        "Canon", "Nikon" -> "Kiểm tra thẻ nhớ, chất lượng ảnh phải có JPEG và bánh xe không ở chế độ quay phim."
        else -> "Kiểm tra thẻ nhớ và mục Still Img. Save Dest. = PC+Camera."
    }

    private fun awaitPhoto(ms: Long, failVi: String) {
        waiting?.cancel()
        waiting = scope.launch {
            delay(ms)
            waiting = null
            photoFailed(failVi)
        }
    }

    private fun photoFailed(textVi: String) {
        waiting?.cancel()
        waiting = null
        events.onProblem(textVi)
        events.onPhoto(null)
    }

    private fun onStored(s: StoredShot) {
        if (waiting != null) {
            waiting?.cancel()
            waiting = null
            events.onPhoto(null)
        }
        events.onCameraShot(s)
    }

    override fun startRecording() = setRecording(true)

    override fun stopRecording() = setRecording(false)

    private fun setRecording(on: Boolean) {
        var why: String? = null
        val refused = {
            events.onProblem(if (on) why ?: "Máy ảnh không quay được. Kiểm tra thẻ nhớ và nút MOVIE có đang bị khóa trong menu không." else "Máy ảnh chưa dừng quay, bấm lại hoặc dừng trên máy ảnh")
            if (on && clip == null) events.onRecorded(null, "", 0, 0)
        }
        command(refused) { control ->
            val ok = control.record(on)
            val problem = control.look.problemVi
            scope.launch {
                why = problem
                when {
                    !ok -> refused()
                    on -> clipRunning()
                    else -> clipEnded()
                }
            }
        }
    }

    private fun clipRunning() {
        if (clip != null) return
        clipStart = System.nanoTime()
        clip = scope.launch {
            while (true) {
                events.onRecording((System.nanoTime() - clipStart) / 1_000_000)
                delay(250)
            }
        }
    }

    private fun clipEnded() {
        val c = clip ?: return
        c.cancel()
        clip = null
        events.onRecorded(null, "", 0, 0)
        events.onCameraClip((System.nanoTime() - clipStart) / 1_000_000, lastFrame)
    }

    private companion object {
        /** Đủ cho phơi sáng lâu và tải một tệp JPEG lớn. */
        const val PHOTO_WAIT_MS = 20_000L
        const val UNFOCUSED_WAIT_MS = 3_000L
        const val NO_FRAME_NS = 4_000_000_000L
    }
}
