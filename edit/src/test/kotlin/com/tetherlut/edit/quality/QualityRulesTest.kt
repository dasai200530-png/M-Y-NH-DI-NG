package com.tetherlut.edit.quality

import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QualityRulesTest {
    private fun photo(id: String, t: Long) =
        Photo(id = id, file = "$id.jpg", displayName = id, source = PhotoSource.CAMERA, captureTimeMs = t, addedAtMs = t)

    private fun info(sharp: Float = 100f, closed: Boolean = false, hash: Long = 0L) =
        QualityInfo(sharpness = sharp, eyesClosed = closed, faces = 1, dHash = hash)

    @Test
    fun eyesClosedAndBlurAbsolute() {
        val photos = listOf(photo("a", 0), photo("b", 100_000), photo("c", 200_000))
        val data = QualityData(
            infos = mapOf(
                "a" to info(closed = true, hash = 1L),
                "b" to info(sharp = 10f, hash = -1L),
                "c" to info(hash = 0x0F0F0F0F0F0F0F0FL),
            ),
        )
        val f = QualityRules.flags(photos, data)
        assertEquals(setOf(QualityFlag.EYES_CLOSED), f["a"].orEmpty())
        assertEquals(setOf(QualityFlag.BLURRY), f["b"].orEmpty())
        assertTrue(f["c"].orEmpty().isEmpty())
    }

    @Test
    fun burstKeepsSharpest() {
        val photos = listOf(photo("a", 0), photo("b", 1000), photo("c", 2000))
        val data = QualityData(infos = mapOf("a" to info(80f), "b" to info(120f), "c" to info(100f)))
        val f = QualityRules.flags(photos, data)
        assertTrue(f["b"].orEmpty().isEmpty())
        assertEquals(setOf(QualityFlag.DUPLICATE), f["a"].orEmpty())
        assertEquals(setOf(QualityFlag.DUPLICATE), f["c"].orEmpty())
    }

    @Test
    fun burstTieKeepsEarlier() {
        val photos = listOf(photo("a", 0), photo("b", 1000))
        val data = QualityData(infos = mapOf("a" to info(100f), "b" to info(100f)))
        val f = QualityRules.flags(photos, data)
        assertTrue(f["a"].orEmpty().isEmpty())
        assertEquals(setOf(QualityFlag.DUPLICATE), f["b"].orEmpty())
    }

    @Test
    fun blurRelativeInsideGroup() {
        val photos = listOf(photo("a", 0), photo("b", 1000))
        val data = QualityData(infos = mapOf("a" to info(200f), "b" to info(80f)))
        val f = QualityRules.flags(photos, data)
        assertEquals(setOf(QualityFlag.BLURRY, QualityFlag.DUPLICATE), f["b"].orEmpty())
    }

    @Test
    fun farApartNotGrouped() {
        val photos = listOf(photo("a", 0), photo("b", 6000))
        val data = QualityData(infos = mapOf("a" to info(100f), "b" to info(100f)))
        val f = QualityRules.flags(photos, data)
        assertTrue(f.values.all { it.isEmpty() })
    }

    @Test
    fun differentHashNotGrouped() {
        val photos = listOf(photo("a", 0), photo("b", 1000))
        val data = QualityData(infos = mapOf("a" to info(hash = 0L), "b" to info(hash = -1L)))
        assertTrue(QualityRules.flags(photos, data).values.all { it.isEmpty() })
    }

    @Test
    fun dismissedAndMissingInfo() {
        val photos = listOf(photo("a", 0), photo("b", 1000), photo("c", 2000))
        val data = QualityData(
            infos = mapOf("a" to info(closed = true), "b" to info()),
            dismissed = setOf("a"),
        )
        val f = QualityRules.flags(photos, data)
        assertTrue(f["a"].orEmpty().isEmpty())
        assertTrue(f["c"].orEmpty().isEmpty())
    }
}
