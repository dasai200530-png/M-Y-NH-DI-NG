package com.tetherlut.edit.drive

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CleanupRulesTest {
    private val day = 86_400_000L
    private val hour = 3_600_000L

    private fun share(id: String, at: Long) = DriveShare(id, "f$id", "l", at, emptyList())

    @Test
    fun sharesExpireAtExactlyDays() {
        val state = DriveSessionState("s", "f", 0, shares = listOf(share("a", 0), share("b", hour)))
        assertEquals(listOf("a"), CleanupRules.expiredShares(state, 7 * day, 7).map { it.id })
        assertEquals(emptyList(), CleanupRules.expiredShares(state, 7 * day - hour, 7).map { it.id })
        assertEquals(listOf("a", "b"), CleanupRules.expiredShares(state, 7 * day + hour, 7).map { it.id })
    }

    @Test
    fun sessionFolderBoundary() {
        val state = DriveSessionState("s", "f", 1000)
        assertTrue(CleanupRules.sessionFolderExpired(state, 1000 + 7 * day, 7))
        assertFalse(CleanupRules.sessionFolderExpired(state, 1000 + 7 * day - 1, 7))
        assertFalse(CleanupRules.sessionFolderExpired(state, 1000 + 6 * day + 23 * hour, 7))
    }
}
