package com.tetherlut.app.ui.status

import com.tetherlut.edit.session.Cull
import com.tetherlut.app.ai.NetKind
import com.tetherlut.app.drive.DriveStatus
import com.tetherlut.app.usb.UsbCameraConnector
import com.tetherlut.edit.session.Session
import com.tetherlut.ptp.CameraState

/** Màu của một ô trên thanh trạng thái. */
enum class Tone { OK, BUSY, IDLE, WARN, ERROR }

data class Chip(val label: String, val tone: Tone)

/** Ô máy ảnh, kèm dòng cảnh báo to (nếu có) và có cho bấm "Thử lại" không. */
data class CameraChip(val label: String, val tone: Tone, val alert: String?, val canRetry: Boolean)

/** Logic thuần của thanh trạng thái trên cùng (test được không cần Android). */
object StatusStripLogic {
    const val UNPLUGGED_VI = "Mất kết nối máy ảnh. Kiểm tra cáp và đầu OTG."

    /**
     * [wasConnected]: trước đó đã kết nối được (để phân biệt "chưa cắm" với "vừa rút cáp").
     */
    fun camera(state: CameraState, problem: String?, lastError: String?, wasConnected: Boolean): CameraChip =
        when (state) {
            is CameraState.Connecting -> CameraChip("Đang nối ${state.brand}", Tone.BUSY, null, false)
            is CameraState.Connected -> CameraChip(state.brand, Tone.OK, null, false)
            is CameraState.Receiving -> {
                val pct = if (state.total > 0) " ${(state.done * 100 / state.total).toInt().coerceIn(0, 100)}%" else ""
                CameraChip("Đang nhận$pct", Tone.BUSY, null, false)
            }
            is CameraState.Error -> CameraChip("Lỗi máy ảnh", Tone.ERROR, state.messageVi, true)
            is CameraState.Disconnected -> {
                val realProblem = problem?.takeIf { it != UsbCameraConnector.NOT_FOUND_VI }
                when {
                    realProblem == UsbCameraConnector.PENDING_VI -> CameraChip("Chờ cho phép", Tone.WARN, realProblem, false)
                    realProblem != null -> CameraChip("Lỗi cáp", Tone.ERROR, realProblem, true)
                    wasConnected -> CameraChip("Đã rút", Tone.ERROR, UNPLUGGED_VI, true)
                    lastError != null -> CameraChip("Chưa cắm", Tone.WARN, "Lần lỗi gần nhất: $lastError", true)
                    else -> CameraChip("Chưa cắm", Tone.IDLE, null, false)
                }
            }
        }

    /** Ảnh chưa Lưu trong buổi đang mở. */
    fun pendingPhotos(session: Session?): Int = session?.photos?.values?.count { it.saved == null && it.cull != Cull.REJECT } ?: 0

    fun network(online: Boolean, kind: NetKind): Chip = when {
        kind == NetKind.NONE -> Chip("Mất mạng", Tone.ERROR)
        !online -> Chip("Mạng yếu", Tone.WARN)
        kind == NetKind.WIFI -> Chip("Wi-Fi", Tone.OK)
        kind == NetKind.CELL -> Chip("4G", Tone.OK)
        else -> Chip("Có mạng", Tone.OK)
    }

    /** null = chưa đăng nhập Drive và không có gì chờ: ẩn ô Drive. */
    fun drive(status: DriveStatus, signedIn: Boolean): Chip? = when {
        status.pausedReason != null && status.pending > 0 -> Chip("Drive dừng · ${status.pending}", Tone.WARN)
        status.uploading != null -> Chip("Đang tải · ${status.pending}", Tone.BUSY)
        status.failedKeys.isNotEmpty() -> Chip("Lỗi tải ${status.failedKeys.size}", Tone.ERROR)
        status.pending > 0 -> Chip("Chờ tải · ${status.pending}", Tone.WARN)
        signedIn -> Chip("Drive xong", Tone.OK)
        else -> null
    }
}
