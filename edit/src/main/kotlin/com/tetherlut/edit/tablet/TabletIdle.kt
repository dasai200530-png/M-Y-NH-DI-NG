package com.tetherlut.edit.tablet

/** Quy tắc tự dừng máy chủ màn khách khi không có máy tính bảng nào nối. */
object TabletIdle {
    const val IDLE_STOP_MS = 1_800_000L

    fun shouldStop(clients: Int, lastActiveAtMs: Long, nowMs: Long, idleMs: Long = IDLE_STOP_MS): Boolean =
        clients == 0 && nowMs - lastActiveAtMs >= idleMs
}
