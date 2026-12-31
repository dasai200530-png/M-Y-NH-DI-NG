package com.tetherlut.edit.qr

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class QrSvgTest {

    @Test
    fun `renders one path segment per dark module`() {
        val m = QrEncoder.encode("https://drive.google.com/drive/folders/1AbC")
        val n = m.size
        val svg = QrSvg.render(m)
        assertTrue(svg.startsWith("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 $n $n\""), svg.take(100))
        assertTrue(svg.contains("shape-rendering=\"crispEdges\""))
        assertTrue(svg.contains("<rect width=\"$n\" height=\"$n\" fill=\"#fff\"/>"))
        var dark = 0
        for (y in 0 until n) for (x in 0 until n) {
            if (m[x, y]) {
                dark++
                val seg = "M$x ${y}h1v1h-1z"
                assertEquals(1, Regex(Regex.escape(seg)).findAll(svg).count(), seg)
            }
        }
        assertEquals(dark, svg.count { it == 'M' })
    }
}
