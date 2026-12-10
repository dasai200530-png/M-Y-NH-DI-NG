package com.tetherlut.app.ui

import com.tetherlut.ptp.CameraState

/**
 * Giữ lại lỗi gần nhất để vẫn hiện sau khi trạng thái chuyển sang Disconnected (do rút cáp);
 * chỉ xóa khi kết nối thành công lần sau.
 */
class StickyError {
    var last: String? = null
        private set

    fun onState(s: CameraState): String? {
        when (s) {
            is CameraState.Error -> last = s.messageVi
            is CameraState.Connected -> last = null
            else -> {}
        }
        return last
    }
}

/** Ưu tiên kích thước trong ObjectInfo; nếu bằng 0 thì dùng kích thước của bitmap đã giải mã. */
fun resolveDimensions(infoWidth: Int, infoHeight: Int, boundsWidth: Int, boundsHeight: Int): Pair<Int, Int> =
    if (infoWidth > 0 && infoHeight > 0) infoWidth to infoHeight else maxOf(boundsWidth, 0) to maxOf(boundsHeight, 0)
