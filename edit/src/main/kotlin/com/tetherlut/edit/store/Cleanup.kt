package com.tetherlut.edit.store

import com.tetherlut.edit.session.Session

object Cleanup {
    const val UNSAVED_TTL_MS = 3 * 24 * 3600 * 1000L
    const val LOW_STORAGE_BYTES = 2L * 1024 * 1024 * 1024

    /** Ids of photos never saved to the gallery that were added more than the TTL ago. */
    fun expiredUnsaved(s: Session, nowMs: Long): Set<String> =
        s.photos.values.filter { it.saved == null && it.addedAtMs + UNSAVED_TTL_MS < nowMs }
            .map { it.id }.toSet()

    fun isLowStorage(freeBytes: Long): Boolean = freeBytes < LOW_STORAGE_BYTES
}
