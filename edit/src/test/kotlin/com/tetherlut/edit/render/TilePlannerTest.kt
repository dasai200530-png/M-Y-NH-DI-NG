package com.tetherlut.edit.render

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TilePlannerTest {
    private fun check(w: Int, h: Int, maxTile: Int) {
        val tiles = TilePlanner.plan(w, h, maxTile)
        assertEquals(w.toLong() * h, tiles.sumOf { it.w.toLong() * it.h })
        for (t in tiles) {
            assertTrue(t.x >= 0 && t.y >= 0 && t.x + t.w <= w && t.y + t.h <= h)
            assertTrue(t.srcW <= maxTile && t.srcH <= maxTile)
            assertTrue(t.srcX >= 0 && t.srcY >= 0 && t.srcX + t.srcW <= w && t.srcY + t.srcH <= h)
            assertTrue(t.srcX <= t.x && t.srcX + t.srcW >= t.x + t.w)
            assertTrue(t.srcY <= t.y && t.srcY + t.srcH >= t.y + t.h)
        }
        for (i in tiles.indices) for (j in i + 1 until tiles.size) {
            val a = tiles[i]
            val b = tiles[j]
            val overlap = a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h
            assertTrue(!overlap)
        }
    }

    @Test
    fun sixThousandByFourThousand() = check(6000, 4000, 2048)

    @Test
    fun twoHundredMegapixel() = check(16320, 12240, 4096)

    @Test
    fun onePixel() {
        val t = TilePlanner.plan(1, 1, 2048)
        assertEquals(1, t.size)
        assertEquals(Tile(0, 0, 1, 1, 0, 0, 1, 1), t[0])
    }
}
