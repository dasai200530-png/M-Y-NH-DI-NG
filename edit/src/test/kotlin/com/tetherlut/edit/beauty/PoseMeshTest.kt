package com.tetherlut.edit.beauty

import com.tetherlut.edit.EditJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PoseMeshTest {
    private fun body(
        hipX: Float = 0.5f,
        shoulderX: Float = hipX,
        hipsVisible: Boolean = true,
        shouldersVisible: Boolean = true,
    ): BodyData {
        val lm = FloatArray(PoseMesh.COUNT * 3)
        fun set(i: Int, x: Float, y: Float, v: Float) {
            lm[3 * i] = x
            lm[3 * i + 1] = y
            lm[3 * i + 2] = v
        }
        val sv = if (shouldersVisible) 0.9f else 0.1f
        val hv = if (hipsVisible) 0.9f else 0.1f
        set(PoseMesh.L_SHOULDER, shoulderX - 0.05f, 0.3f, sv)
        set(PoseMesh.R_SHOULDER, shoulderX + 0.05f, 0.3f, sv)
        set(PoseMesh.L_HIP, hipX - 0.04f, 0.6f, hv)
        set(PoseMesh.R_HIP, hipX + 0.04f, 0.6f, hv)
        return BodyData(lm)
    }

    @Test
    fun pointScalesToPixels() {
        val p = body().point(PoseMesh.L_SHOULDER, 1000, 2000)
        assertEquals(450f, p.x, 1e-3f)
        assertEquals(600f, p.y, 1e-3f)
    }

    @Test
    fun visibleThresholdIsHalf() {
        val lm = FloatArray(PoseMesh.COUNT * 3)
        lm[3 * 5 + 2] = 0.5f
        lm[3 * 6 + 2] = 0.49f
        val b = BodyData(lm)
        assertTrue(b.visible(5))
        assertFalse(b.visible(6))
    }

    @Test
    fun centerXUsesHipsElseShoulders() {
        assertEquals(0.7f, body(hipX = 0.7f, shoulderX = 0.4f).centerX, 1e-5f)
        assertEquals(0.4f, body(hipX = 0.7f, shoulderX = 0.4f, hipsVisible = false).centerX, 1e-5f)
    }

    @Test
    fun sortedLeftToRightOrdersByCenterX() {
        val a = body(hipX = 0.8f)
        val b = body(hipX = 0.2f)
        val c = body(hipX = 0.5f)
        assertEquals(listOf(b, c, a), listOf(a, b, c).sortedLeftToRight())
    }

    @Test
    fun valueEquality() {
        assertEquals(body(0.3f), body(0.3f))
        assertEquals(body(0.3f).hashCode(), body(0.3f).hashCode())
        assertNotEquals(body(0.3f), body(0.4f))
    }

    @Test
    fun badSizeRejected() {
        assertFailsWith<IllegalArgumentException> { BodyData(FloatArray(10)) }
    }

    @Test
    fun jsonRoundTripWithBodies() {
        val a = PhotoAnalysis(
            version = PhotoAnalysis.CURRENT_VERSION,
            imageW = 40, imageH = 30, faces = emptyList(), maskW = 4, maskH = 3,
            bodies = listOf(body(0.3f), body(0.7f)),
        )
        val json = EditJson.encodeToString(PhotoAnalysis.serializer(), a)
        val back = EditJson.decodeFromString(PhotoAnalysis.serializer(), json)
        assertEquals(a, back)
        assertEquals(PhotoAnalysis.CURRENT_VERSION, back.version)
        assertEquals(a.key, back.key)
    }

    @Test
    fun v1JsonDecodesWithEmptyBodies() {
        val v1 = """{"imageW":40,"imageH":30,"faces":[],"maskW":4,"maskH":3}"""
        val a = EditJson.decodeFromString(PhotoAnalysis.serializer(), v1)
        assertEquals(1, a.version)
        assertTrue(a.bodies.isEmpty())
        val explicit = """{"version":1,"imageW":40,"imageH":30,"faces":[],"maskW":4,"maskH":3}"""
        assertEquals(1, EditJson.decodeFromString(PhotoAnalysis.serializer(), explicit).version)
    }
}
