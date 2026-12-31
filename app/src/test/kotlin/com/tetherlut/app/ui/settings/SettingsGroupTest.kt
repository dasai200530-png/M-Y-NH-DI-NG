package com.tetherlut.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsGroupTest {
    @Test
    fun groupsFollowTheRequestedOrder() {
        assertEquals(
            listOf("Giao diện", "Máy ảnh", "Màu (LUT)", "Gửi ảnh", "Logo", "AI", "Bộ nhớ máy", "Nhật ký lỗi"),
            SettingsGroupId.entries.map { it.title },
        )
    }

    @Test
    fun everyGroupHasAShortSubtitle() {
        for (g in SettingsGroupId.entries) {
            assertTrue(g.name, g.subtitle.isNotBlank() && g.subtitle.length <= 48)
        }
    }
}
