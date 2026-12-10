package com.tetherlut.edit.lut

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CubeLutTest {
    private fun identity(n: Int): String {
        val sb = StringBuilder("LUT_3D_SIZE $n\n")
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            sb.append("${r / (n - 1f)} ${g / (n - 1f)} ${b / (n - 1f)}\n")
        }
        return sb.toString()
    }

    @Test fun boUtf8BomDauTep() {
        val lut = CubeParser.parse("﻿TITLE \"X\"\n" + identity(2))
        assertEquals("X", lut.title)
        assertEquals(2, lut.size)
    }

    @Test fun inputRangeDatDomain() {
        val lut = CubeParser.parse("LUT_3D_INPUT_RANGE 0.25 0.75\n" + identity(2))
        assertContentEquals(floatArrayOf(0.25f, 0.25f, 0.25f), lut.domainMin)
        assertContentEquals(floatArrayOf(0.75f, 0.75f, 0.75f), lut.domainMax)
    }

    @Test fun boQuaTuKhoaLa() {
        val lut = CubeParser.parse("LUT_IN_VIDEO_RANGE 0 1\nFOO bar\n" + identity(2))
        assertEquals(2, lut.size)
    }

    @Test fun lut3dSizeLanHai() {
        assertFailsWith<LutFormatException> {
            CubeParser.parse("LUT_3D_SIZE 2\n" + identity(2))
        }
    }

    @Test fun fileHopLe() {
        val text = "# chú thích\r\nTITLE \"Ấm áp\"\r\n\r\nDOMAIN_MIN 0 0 0\r\nLUT_3D_SIZE 2\r\n" +
            (0 until 8).joinToString("\r\n") { "0.$it 0.1 0.2" } + "\r\n"
        val lut = CubeParser.parse(text)
        assertEquals(2, lut.size)
        assertEquals("Ấm áp", lut.title)
        assertEquals(24, lut.data.size)
    }

    @Test fun thieuDong() {
        val e = assertFailsWith<LutFormatException> {
            CubeParser.parse("LUT_3D_SIZE 2\n0 0 0\n1 1 1\n")
        }
        assertContains(e.messageVi, "thiếu dữ liệu")
    }

    @Test fun lut1d() {
        val e = assertFailsWith<LutFormatException> { CubeParser.parse("LUT_1D_SIZE 1024\n") }
        assertContains(e.messageVi, "LUT 1D")
    }

    @Test fun kichThuocNgoaiKhoang() {
        assertFailsWith<LutFormatException> { CubeParser.parse("LUT_3D_SIZE 1\n0 0 0\n") }
        assertFailsWith<LutFormatException> { CubeParser.parse("LUT_3D_SIZE 66\n0 0 0\n") }
    }

    @Test fun soKhongDocDuoc() {
        val e = assertFailsWith<LutFormatException> {
            CubeParser.parse("LUT_3D_SIZE 2\n0 0 0\n0.5 abc 0.1\n")
        }
        assertContains(e.messageVi, "dòng 3")
    }

    @Test fun identityNoiSuy() {
        val lut = CubeParser.parse(identity(17))
        val out = FloatArray(3)
        lut.sample(0.3f, 0.6f, 0.9f, out)
        assertEquals(0.3f, out[0], 1e-5f)
        assertEquals(0.6f, out[1], 1e-5f)
        assertEquals(0.9f, out[2], 1e-5f)
        val mid = 2.5f / 16f // giữa nút 2 và nút 3
        lut.sample(mid, mid, mid, out)
        assertEquals(mid, out[0], 1e-5f)
        assertEquals(mid, out[1], 1e-5f)
        assertEquals(mid, out[2], 1e-5f)
    }

    @Test fun trilinearVaKep() {
        // chỉ nút (r=1,g=1,b=0) cho R' = 1
        val data = FloatArray(24)
        data[(0 * 4 + 1 * 2 + 1) * 3] = 1f
        val lut = CubeLut(2, data, floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f), null)
        val out = FloatArray(3)
        lut.sample(0.5f, 0.5f, 0.5f, out)
        assertEquals(0.125f, out[0], 1e-6f)
        lut.sample(2f, 2f, -1f, out)
        assertEquals(1f, out[0], 1e-6f)
    }

    @Test fun mienGiaTri() {
        // R' = 1 ở các nút r=1; domain R 0.2..0.6 → r=0.4 ứng với u=0.5
        val data = FloatArray(24)
        for (i in 0 until 8) if (i % 2 == 1) data[i * 3] = 1f
        val lut = CubeLut(2, data, floatArrayOf(0.2f, 0f, 0f), floatArrayOf(0.6f, 1f, 1f), null)
        val out = FloatArray(3)
        lut.sample(0.4f, 0f, 0f, out)
        assertEquals(0.5f, out[0], 1e-6f)
    }

    @Test fun khuHoi() {
        val lut = CubeParser.parse("TITLE \"Thử\"\n" + identity(5))
        val back = CubeParser.parse(lut.toCubeText())
        assertEquals(lut.size, back.size)
        assertEquals(lut.title, back.title)
        assertContentEquals(lut.data, back.data)
        assertContentEquals(lut.domainMin, back.domainMin)
        assertContentEquals(lut.domainMax, back.domainMax)
    }

    @Test fun lutCoSan() {
        val all = BuiltInLuts.all
        assertEquals(
            listOf("Ấm áp", "Mát lạnh", "Film nhạt", "Tương phản cao", "Đen trắng"),
            all.map { it.first },
        )
        all.forEach { (_, l) ->
            assertEquals(33, l.size)
            assertTrue(l.data.all { it in 0f..1f })
        }
        val bw = all.first { it.first == "Đen trắng" }.second
        val out = FloatArray(3)
        for ((r, g, b) in listOf(Triple(0.1f, 0.5f, 0.9f), Triple(1f, 0f, 0f), Triple(0.3f, 0.3f, 0.7f))) {
            bw.sample(r, g, b, out)
            assertEquals(out[0], out[1], 1e-5f)
            assertEquals(out[1], out[2], 1e-5f)
        }
    }
}
