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
    fun missingOrCorruptFileGivesDefaults() {
        assertEquals(DriveSettings(), store().get())
        val f = File(tmp.root, "drive/settings.json")
        f.parentFile.mkdirs()
        f.writeText("{not json")
        assertEquals(DriveSettings(), store().get())
    }
}
