package com.tetherlut.edit.drive

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DriveStateStoreTest {
    @TempDir
    lateinit var dir: File

    private fun state(id: String) = DriveSessionState(
        sessionId = id, folderId = "f", createdAtMs = 5,
        items = mapOf("p:a" to DriveItem("p:a", "d1", 10, null, 2, 99)),
        shares = listOf(DriveShare("sh", "fo", "http://l", 6, listOf("p:a"), setOf("p:a"))),
    )

    @Test
    fun roundTrip() {
        val store = DriveStateStore(File(dir, "drive"))
        assertNull(store.load("s1"))
        store.save(state("s1"))
        assertEquals(state("s1"), store.load("s1"))
        assertEquals(null, store.loadRoot())
        store.saveRoot(DriveRoot("root1"))
        assertEquals(DriveRoot("root1"), store.loadRoot())
    }

    @Test
    fun allSkipsRootAndCorrupt() {
        val store = DriveStateStore(dir)
        store.save(state("s1"))
        store.save(state("s2"))
        store.saveRoot(DriveRoot("r"))
        File(dir, "bad.json").writeText("{not json")
        assertNull(store.load("bad"))
        assertEquals(listOf("s1", "s2"), store.all().map { it.sessionId })
    }

    @Test
    fun corruptRootReturnsNull() {
        File(dir, "root.json").writeText("garbage")
        assertNull(DriveStateStore(dir).loadRoot())
    }
}
