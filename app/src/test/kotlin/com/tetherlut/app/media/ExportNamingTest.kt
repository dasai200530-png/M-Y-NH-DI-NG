package com.tetherlut.app.media

import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Scene
import com.tetherlut.edit.session.Session
import java.time.ZoneId
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class ExportNamingTest {
    @Test
    fun fileName() {
        assertEquals("DSC01234_TL.jpg", ExportNaming.fileName("DSC01234.JPG"))
        assertEquals("IMG 5_TL.jpg", ExportNaming.fileName("IMG 5.heic"))
        assertEquals("khong_duoi_TL.jpg", ExportNaming.fileName("khong_duoi"))
    }

    @Test
    fun uniqueName() {
        assertEquals("A_TL.jpg", ExportNaming.uniqueName("A_TL.jpg") { false })
        assertEquals("A_TL (2).jpg", ExportNaming.uniqueName("A_TL.jpg") { it == "A_TL.jpg" })
        val taken = setOf("A_TL.jpg", "A_TL (2).jpg")
        assertEquals("A_TL (3).jpg", ExportNaming.uniqueName("A_TL.jpg") { it in taken })
    }

    @Test
    fun relativePath() {
        assertEquals("Pictures/TetherLUT/LanMinh 10", ExportNaming.relativePath("Lan/Minh: 10?"))
        assertEquals("Pictures/TetherLUT", ExportNaming.relativePath("///"))
    }

    private fun photo(id: String, name: String, raw: String?, lut: String?, saved: Boolean, t: Long) = Photo(
        id = id, file = "originals/$id.jpg", displayName = name, source = PhotoSource.CAMERA,
        captureTimeMs = t, addedAtMs = t, rawFileName = raw,
        layer = EditLayer(lutId = lut?.let { LutRef.Use(it) }),
        saved = if (saved) SavedInfo("content://x/$id", "k", t) else null,
    )

    private val session = Session(
        id = "s", name = "S", createdAtMs = 0,
        scenes = listOf(Scene("c1", "Cảnh, \"một\"", EditLayer(), listOf("a", "b", "c", "d"))),
        photos = listOf(
            photo("a", "DSC1.JPG", "DSC1.ARW", "l1", true, 0),
            photo("b", "DSC2.JPG", null, "gone", true, 1000),
            photo("c", "DSC3.JPG", "DSC3.ARW", null, true, 2000),
            photo("d", "DSC4.JPG", "DSC4.ARW", "l1", false, 3000),
        ).associateBy { it.id },
    )

    @Test
    fun csv() {
        val csv = RawListExporter.csv(session, { if (it == "l1") "Phim, A" else null }, ZoneId.of("UTC"))
        assertTrue(csv.startsWith("﻿"))
        val lines = csv.removePrefix("﻿").trimEnd().split("\r\n")
        assertEquals("anh_da_luu,raw,gio_chup,lut,canh", lines[0])
        assertEquals(4, lines.size)
        assertEquals("DSC1_TL.jpg,DSC1.ARW,1970-01-01 00:00:00,\"Phim, A\",\"Cảnh, \"\"một\"\"\"", lines[1])
        assertEquals("DSC2_TL.jpg,,1970-01-01 00:00:01,(đã xóa),\"Cảnh, \"\"một\"\"\"", lines[2])
        assertEquals("DSC3_TL.jpg,DSC3.ARW,1970-01-01 00:00:02,,\"Cảnh, \"\"một\"\"\"", lines[3])
    }

    @Test
    fun videoNamesAndPaths() {
        val t = 1_797_156_900_000L // 2026-12-13T10:15:00Z
        assertEquals("Lan & Minh_video_20261213_101500.mp4", ExportNaming.videoFileName("Lan & Minh", t, java.time.ZoneOffset.UTC))
        assertTrue(ExportNaming.videoFileName("", t, java.time.ZoneOffset.UTC).startsWith("TetherLUT_video_"))
        assertEquals("Movies/TetherLUT/LanMinh", ExportNaming.videoRelativePath("Lan/Minh"))
        assertEquals("Movies/TetherLUT", ExportNaming.videoRelativePath(""))
        assertTrue(MediaStoreWriter.isVideo("video/mp4"))
        assertTrue(!MediaStoreWriter.isVideo("image/jpeg"))
    }
}
