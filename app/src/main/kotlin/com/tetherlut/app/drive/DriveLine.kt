package com.tetherlut.app.drive

/** Dòng trạng thái Drive trên màn Buổi. */
sealed interface DriveLine {
    data object None : DriveLine

    /** Cần đăng nhập lại: ở lại cho đến khi người dùng đăng nhập lại (cùng nguồn với Cài đặt). */
    data object Reauth : DriveLine

    data class Paused(val reasonVi: String) : DriveLine

    data object WaitingNetwork : DriveLine

    data object AutoOff : DriveLine

    data class Uploading(val n: Int) : DriveLine
}

/** Chọn dòng trạng thái Drive (thuần, kiểm thử được). "Đang tải lên" chỉ khi đăng nhập, có mạng và tự tải lên đang bật. */
object DriveLineLogic {
    fun of(
        signedIn: Boolean,
        needsReauth: Boolean,
        online: Boolean,
        uploadOnSave: Boolean,
        pending: Int,
        pausedReason: String?,
    ): DriveLine = when {
        needsReauth -> DriveLine.Reauth
        !signedIn -> DriveLine.None
        pausedReason != null -> DriveLine.Paused(pausedReason)
        pending > 0 && !online -> DriveLine.WaitingNetwork
        !uploadOnSave -> DriveLine.AutoOff
        pending > 0 -> DriveLine.Uploading(pending)
        else -> DriveLine.None
    }
}
