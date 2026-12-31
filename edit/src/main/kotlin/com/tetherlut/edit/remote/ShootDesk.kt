package com.tetherlut.edit.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Camera của máy chụp, nhìn từ [ShootDesk]. Kết quả báo lại qua các hàm `on...` của desk. */
interface ShootRig {
    fun setMode(mode: ShotKind)
    fun flip()
    fun zoom(ratio: Float)
    fun focus(x: Float, y: Float)
    fun torch(on: Boolean)
    fun takePhoto()
    fun startRecording()
    fun stopRecording()
}

/**
 * Luật bấm máy ở máy chụp: lệnh từ máy điều khiển và nút trên chính máy chụp đi chung một đường nên không giẫm nhau
 * (đang quay thì không đổi ống kính, đang hẹn giờ thì bấm nữa không thành hai ảnh). Mọi hàm gọi trên cùng một luồng.
 */
class ShootDesk(
    private val rig: ShootRig,
    private val scope: CoroutineScope,
    /** Mỗi giây của hẹn giờ, để kêu bíp cho người đứng xa nghe. */
    private val onTick: (left: Int) -> Unit = {},
) {
    private val _status = MutableStateFlow(CamStatus())
    val status: StateFlow<CamStatus> = _status.asStateFlow()
    private var timer: Job? = null

    /** Đã xin bắt đầu quay mà camera chưa báo lại. */
    private var starting = false

    private val now get() = _status.value
    private val occupied get() = now.busy || now.recording || starting || timer != null

    fun handle(msg: RemoteMsg) {
        when (msg) {
            is RemoteMsg.Shutter -> shutter(msg.timerS.coerceIn(0, MAX_TIMER_S))
            is RemoteMsg.Stop -> stop()
            is RemoteMsg.SetMode -> if (now.ready && !occupied && now.mode != msg.mode) rig.setMode(msg.mode)
            is RemoteMsg.Flip -> if (now.ready && !occupied && now.canFlip) rig.flip()
            is RemoteMsg.Zoom -> if (now.ready && msg.ratio.isFinite()) rig.zoom(msg.ratio.coerceIn(now.minZoom, maxOf(now.minZoom, now.maxZoom)))
            is RemoteMsg.Focus -> if (now.ready && msg.x in 0f..1f && msg.y in 0f..1f) rig.focus(msg.x, msg.y)
            is RemoteMsg.Torch -> if (now.ready && now.hasTorch) rig.torch(msg.on)
            else -> Unit
        }
    }

    /** Camera báo thông tin mới (chế độ, zoom, đèn, pin...). */
    fun update(change: (CamStatus) -> CamStatus) {
        _status.value = change(now)
        if (!now.ready) cancelTimer()
    }

    fun onPhotoDone() = update { it.copy(busy = false) }

    fun onRecording(ms: Long) {
        starting = false
        // Chỉ đổi khi sang giây mới, để không gửi trạng thái dồn dập.
        if (!now.recording || ms / 1000 != now.recordedMs / 1000) update { it.copy(recording = true, recordedMs = ms) }
    }

    fun onRecordingEnded() {
        starting = false
        update { it.copy(recording = false, recordedMs = 0) }
    }

    private fun shutter(timerS: Int) {
        if (!now.ready || occupied) return
        if (timerS == 0) return fire()
        timer = scope.launch {
            for (left in timerS downTo 1) {
                update { it.copy(countdown = left) }
                onTick(left)
                delay(1_000)
            }
            timer = null
            update { it.copy(countdown = 0) }
            fire()
        }
    }

    private fun fire() {
        if (!now.ready) return
        if (now.mode == ShotKind.PHOTO) {
            update { it.copy(busy = true) }
            rig.takePhoto()
        } else {
            starting = true
            rig.startRecording()
        }
    }

    private fun stop() {
        if (timer != null) cancelTimer() else if (now.recording || starting) rig.stopRecording()
    }

    private fun cancelTimer() {
        timer?.cancel() ?: return
        timer = null
        _status.value = now.copy(countdown = 0)
    }

    companion object {
        const val MAX_TIMER_S = 30
    }
}
