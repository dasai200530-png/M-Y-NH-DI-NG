package com.tetherlut.edit.drive

object CleanupRules {
    private const val DAY_MS = 86_400_000L

    fun expiredShares(state: DriveSessionState, nowMs: Long, days: Int): List<DriveShare> =
        state.shares.filter { nowMs - it.createdAtMs >= days * DAY_MS }

    fun sessionFolderExpired(state: DriveSessionState, nowMs: Long, days: Int): Boolean =
        nowMs - state.createdAtMs >= days * DAY_MS
}
