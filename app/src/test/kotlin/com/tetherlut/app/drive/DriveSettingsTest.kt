package com.tetherlut.app.drive

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DriveSettingsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun store() = DriveSettingsStore(File(tmp.root, "drive/settings.json")) {}

    @Test
    fun roundTrips() {
        store().update { it.copy(uploadOnSave = false, retentionDays = 12) }
        assertEquals(DriveSettings(false, 12), store().get())
    }

    @Test
    fun retentionIsClamped() {
        assertEquals(1, store().update { it.copy(retentionDays = 0) }.retentionDays)
        assertEquals(30, store().update { it.copy(retentionDays = 99) }.retentionDays)
        assertEquals(30, store().get().retentionDays)
    }

    @Test
    fun inMemoryFlowFollowsLoadAndUpdateWithoutReadingDiskAgain() {
        val a = store()
        assertEquals(DriveSettings(), a.flow.value)
        a.update { it.copy(uploadOnSave = false, retentionDays = 3) }
        assertEquals(DriveSettings(false, 3), a.flow.value)
        val b = store()
        assertEquals(DriveSettings(), b.flow.value) // not loaded yet: defaults, no disk read
        b.ensureLoaded()
        assertEquals(DriveSettings(false, 3), b.flow.value)
    }

    @Test
    fun missingOrCorruptFileGivesDefaults() {
        assertEquals(DriveSettings(), store().get())
        val f = File(tmp.root, "drive/settings.json")
        f.parentFile.mkdirs()
        f.writeText("{not json")
        assertEquals(DriveSettings(), store().get())
    }
}
