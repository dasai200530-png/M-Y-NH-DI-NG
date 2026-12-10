package com.tetherlut.edit.beauty

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Frontal synthetic face, normalized coords; unlisted landmarks sit at the face center. */
object SyntheticFace {
    fun frontal(cx: Float = 0.5f, cy: Float = 0.5f, scale: Float = 1f): FaceData {
        val a = FloatArray(FaceMesh.COUNT * 2)
        for (i in 0 until FaceMesh.COUNT) {
            a[2 * i] = cx
            a[2 * i + 1] = cy
        }
        fun set(i: Int, x: Float, y: Float) {
            a[2 * i] = cx + (x - 0.5f) * scale
            a[2 * i + 1] = cy + (y - 0.5f) * scale
        }
        FaceMesh.OVAL.forEachIndexed { n, i ->
            val t = 2.0 * PI * n / FaceMesh.OVAL.size - PI / 2
            set(i, 0.5f + 0.2f * cos(t).toFloat(), 0.5f + 0.27f * sin(t).toFloat())
        }
        set(10, 0.5f, 0.23f); set(152, 0.5f, 0.77f); set(234, 0.3f, 0.5f); set(454, 0.7f, 0.5f)
        set(168, 0.5f, 0.4f)
        set(33, 0.36f, 0.42f); set(133, 0.45f, 0.42f); set(263, 0.64f, 0.42f); set(362, 0.55f, 0.42f)
        set(468, 0.405f, 0.42f); set(473, 0.595f, 0.42f)
        set(48, 0.45f, 0.56f); set(278, 0.55f, 0.56f); set(4, 0.5f, 0.55f)
        set(172, 0.40f, 0.70f); set(136, 0.35f, 0.64f); set(150, 0.32f, 0.58f)
        set(397, 0.60f, 0.70f); set(365, 0.65f, 0.64f); set(379, 0.68f, 0.58f)
        set(149, 0.44f, 0.74f); set(378, 0.56f, 0.74f)
        return FaceData(a)
    }

    /** Rotates around (0.5, 0.5) by [deg] degrees; use with a square image. */
    fun rotated(f: FaceData, deg: Double): FaceData {
        val t = Math.toRadians(deg)
        val c = cos(t).toFloat()
        val s = sin(t).toFloat()
        val a = f.landmarks.copyOf()
        for (i in 0 until FaceMesh.COUNT) {
            val x = a[2 * i] - 0.5f
            val y = a[2 * i + 1] - 0.5f
            a[2 * i] = 0.5f + x * c - y * s
            a[2 * i + 1] = 0.5f + x * s + y * c
        }
        return FaceData(a)
    }
}
