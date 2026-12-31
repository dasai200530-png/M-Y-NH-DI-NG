package com.tetherlut.edit.render

data class Tile(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val srcX: Int,
    val srcY: Int,
    val srcW: Int,
    val srcH: Int,
)

object TilePlanner {
    /** Non-overlapping tiles covering the image; each source region is the tile grown by [margin], clamped to the image. */
    fun plan(width: Int, height: Int, maxTile: Int, margin: Int = 1): List<Tile> {
        val step = maxTile - 2 * margin
        require(width > 0 && height > 0 && step > 0) { "invalid size" }
        val tiles = ArrayList<Tile>()
        var y = 0
        while (y < height) {
            val h = minOf(step, height - y)
            var x = 0
            while (x < width) {
                val w = minOf(step, width - x)
                val sx = maxOf(0, x - margin)
                val sy = maxOf(0, y - margin)
                val ex = minOf(width, x + w + margin)
                val ey = minOf(height, y + h + margin)
                tiles.add(Tile(x, y, w, h, sx, sy, ex - sx, ey - sy))
                x += w
            }
            y += h
        }
        return tiles
    }
}
