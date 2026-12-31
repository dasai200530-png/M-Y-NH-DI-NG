package com.tetherlut.app.film

import com.tetherlut.app.render.BeautyShaderSource
import com.tetherlut.app.render.EffectShaderSource
import com.tetherlut.app.render.ShaderSource
import com.tetherlut.edit.film.FilmClip
import com.tetherlut.edit.film.FilmFit
import com.tetherlut.edit.film.FilmFrame
import com.tetherlut.edit.film.FilmPlacement
import com.tetherlut.edit.film.FilmProject
import com.tetherlut.edit.video.PxRect
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmPainterTest {
    @Test
    fun `khung diem anh doi sang NDC voi hang dau o -1`() {
        assertArrayEquals(floatArrayOf(-1f, -1f, 1f, 1f), FilmPainter.ndc(PxRect(0, 0, 100, 200), 100, 200), 0f)
        assertArrayEquals(floatArrayOf(-1f, -0.5f, 0f, 0f), FilmPainter.ndc(PxRect(0, 50, 50, 50), 100, 200), 1e-6f)
    }

    @Test
    fun `so mau theo muc thu nho`() {
        assertEquals(1, FilmPainter.taps(0.5f))
        assertEquals(1, FilmPainter.taps(1f))
        assertEquals(2, FilmPainter.taps(2f)) // 4K → 1080p
        assertEquals(4, FilmPainter.taps(3.56f)) // 4K ngang cắt vào khung dọc xem trước
        assertEquals(6, FilmPainter.taps(40f))
    }

    @Test
    fun `hinh xem truoc giu ti le va so chan`() {
        for (f in FilmFrame.entries) {
            val (w, h) = FilmStills.size(FilmProject(frame = f), 960)
            assertTrue("$f $w $h", w % 2 == 0 && h % 2 == 0 && maxOf(w, h) == 960)
            assertEquals(f.w.toFloat() / f.h, w.toFloat() / h, 0.005f)
        }
    }

    @Test
    fun `ma shader hop le, ghi ra tep khi can kiem bang GPU that`() {
        val all = mapOf(
            "film.vert" to FilmShaderSource.VERTEX, "scale.frag" to FilmShaderSource.SCALE, "blur.frag" to FilmShaderSource.BLUR,
            "color.vert" to ShaderSource.VERTEX, "color.frag" to ShaderSource.FRAGMENT,
            "effect.vert" to EffectShaderSource.VERTEX, "effect.frag" to EffectShaderSource.FRAGMENT,
            "beauty.vert" to BeautyShaderSource.VERTEX, "skin.frag" to BeautyShaderSource.SKIN_FRAGMENT,
        )
        all.values.forEach { assertTrue(it.startsWith("#version 300 es\n")) }
        val dir = System.getProperty("tetherlut.shotDir").orEmpty().ifEmpty { return }
        File(dir).mkdirs()
        all.forEach { (n, s) -> File(dir, n).writeText(s) }
        val places = FilmFit.entries.flatMap { fit -> listOf(0f, 0.5f, 1f).map { fx -> FilmPlacement.place(1920, 1080, 540, 960, fit, fx) to "$fit-$fx" } }
        File(dir, "places.json").writeText(
            places.joinToString(",\n", "[", "]") { (p, n) ->
                val b = p.backdrop
                """{"name":"$n","src":[${p.src.x0},${p.src.y0},${p.src.x1},${p.src.y1}],"dst":[${p.dst.x},${p.dst.y},${p.dst.w},${p.dst.h}],""" +
                    """"back":${b?.let { "[${it.x0},${it.y0},${it.x1},${it.y1}]" }}}"""
            },
        )
        assertEquals(6, places.size)
    }

    @Test
    fun `clip dung het tep thi khong dat moc cuoi`() {
        val c = FilmClip("a", "content://x/1", "a", 5000, 1920, 1080, true)
        assertEquals(5000, c.outMs)
        assertEquals(2500, c.copy(speed = 2f).playMs)
    }
}
