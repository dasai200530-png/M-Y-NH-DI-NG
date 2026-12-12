package com.tetherlut.edit.quality

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class QualityStoreTest {
    private fun dir(): File = Files.createTempDirectory("quality").toFile()

    @Test
    fun roundTripKeepsLongHashExactly() {
        val d = dir()
        val hash = 0x7EDCBA9876543211L
        val data = QualityData(
            infos = mapOf("a" to QualityInfo(12.5f, true, 2, hash), "b" to QualityInfo(1f, false, 0, Long.MIN_VALUE)),
            dismissed = setOf("b"),
        )
        QualityStore(d).update { data }
        assertEquals(data, QualityStore(d).load())
    }

    @Test
    fun updateAppliesFunction() {
        val d = dir()
        val s = QualityStore(d)
        s.update { it.copy(dismissed = it.dismissed + "x") }
        s.update { it.copy(dismissed = it.dismissed + "y") }
        assertEquals(setOf("x", "y"), s.load().dismissed)
    }

    @Test
    fun garbageGivesDefault() {
        val d = dir()
        File(d, "quality.json").writeText("not json {{")
        assertEquals(QualityData(), QualityStore(d).load())
        assertEquals(QualityData(), QualityStore(File(d, "missing")).load())
    }
}
