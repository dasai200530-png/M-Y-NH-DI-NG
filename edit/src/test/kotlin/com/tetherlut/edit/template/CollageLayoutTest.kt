package com.tetherlut.edit.template

import kotlin.test.Test
import kotlin.test.assertEquals

class CollageLayoutTest {
    @Test
    fun cellRectScalesToPixels() {
        val r = CollageLayout.cellRect(TemplateCell(0.1f, 0.2f, 0.5f, 0.25f, 0), 1000, 2000)
        assertEquals(FloatRect(100f, 400f, 500f, 500f), r)
    }

    @Test
    fun landscapeInSquareCellCoversAndPans() {
        // image 400x200 in 100x100 cell: scale = 0.5, drawn 200x100, free x = 100
        val c = CollageLayout.placement(100f, 100f, 400f, 200f, 1f, 0f, 0f)
        assertEquals(0.5f, c.scale)
        assertEquals(-50f, c.dx)
        assertEquals(0f, c.dy)
        assertEquals(0f, CollageLayout.placement(100f, 100f, 400f, 200f, 1f, -1f, 0f).dx)
        assertEquals(-100f, CollageLayout.placement(100f, 100f, 400f, 200f, 1f, 1f, 0f).dx)
    }

    @Test
    fun zoomBelowOneClampsAndAboveFiveClamps() {
        val one = CollageLayout.placement(100f, 100f, 400f, 200f, 1f, 0f, 0f)
        assertEquals(one, CollageLayout.placement(100f, 100f, 400f, 200f, 0.5f, 0f, 0f))
        assertEquals(one.scale * 5f, CollageLayout.placement(100f, 100f, 400f, 200f, 9f, 0f, 0f).scale)
    }

    @Test
    fun panIsClampedSoImageAlwaysCovers() {
        val p = CollageLayout.placement(100f, 100f, 400f, 200f, 2f, 7f, -7f)
        val free = 400f * p.scale - 100f
        assertEquals(-free, p.dx)
        assertEquals(0f, p.dy)
    }
}
