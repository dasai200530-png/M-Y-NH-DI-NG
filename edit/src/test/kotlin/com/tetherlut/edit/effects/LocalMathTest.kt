package com.tetherlut.edit.effects

import com.tetherlut.edit.EditJson
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.resolve
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalMathTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun ch(c: Int, s: Int) = (c shr s) and 0xFF

    @Test
    fun radialIsFullInsideAndZeroOutside() {
        val m = LocalMask(LocalKind.RADIAL, 0.5f, 0.5f, 0.2f, 0.2f, feather = 0.5f)
        assertEquals(1f, LocalMath.weight(m, 0.5f, 0.5f, 1f))
        assertEquals(1f, LocalMath.weight(m, 0.55f, 0.5f, 1f))
        assertEquals(0f, LocalMath.weight(m, 0.75f, 0.5f, 1f))
        val mid = LocalMath.weight(m, 0.65f, 0.5f, 1f)
        assertTrue(mid > 0f && mid < 1f)
        val inv = m.copy(invert = true)
        assertEquals(0f, LocalMath.weight(inv, 0.5f, 0.5f, 1f))
        assertEquals(1f, LocalMath.weight(inv, 0.9f, 0.9f, 1f))
    }

    @Test
    fun linearGoesFromFullAtAToZeroAtB() {
        val m = LocalMask.newLinear()
        assertEquals(1f, LocalMath.weight(m, 0.3f, 0f, 1.5f))
        assertEquals(0f, LocalMath.weight(m, 0.3f, 0.6f, 1.5f))
        val half = LocalMath.weight(m, 0.9f, (m.ay + m.by) / 2f, 1.5f)
        assertTrue(abs(half - 0.5f) < 1e-4f, "$half")
    }

    @Test
    fun applyFollowsEachSlider() {
        fun run(m: LocalMask): FloatArray = floatArrayOf(0.4f, 0.5f, 0.6f).also { LocalMath.apply(it, m, 1f) }
        val base = LocalMask.newLinear()
        val up = run(base.copy(exposure = 100f))
        assertTrue(abs(up[1] - 0.5f * 2.8284f) < 1e-3f, "${up[1]}")
        val flat = run(base.copy(contrast = -100f))
        assertTrue(abs(flat[0] - (0.5f - 0.1f * 0.3f)) < 1e-5f)
        val grey = run(base.copy(saturation = -100f))
        assertTrue(abs(grey[0] - grey[2]) < 1e-6f)
        val warm = run(base.copy(warmth = 100f))
        assertTrue(warm[0] > 0.4f && warm[2] < 0.6f && warm[1] == 0.5f)
        val none = floatArrayOf(0.4f, 0.5f, 0.6f).also { LocalMath.apply(it, base.copy(exposure = 100f), 0f) }
        assertEquals(listOf(0.4f, 0.5f, 0.6f), none.toList())
    }

    @Test
    fun effectStageBrightensOnlyInsideTheRadial() {
        val w = 100
        val h = 50
        val src = IntArray(w * h) { rgb(100, 100, 100) }
        val m = LocalMask(LocalKind.RADIAL, 0.5f, 0.5f, 0.15f, 0.3f, exposure = 60f)
        val p = EditParams(null, emptyMap(), locals = listOf(m, LocalMask.newLinear()))
        val s = EffectSettings.from(p)
        assertEquals(1, s.locals.size) // the linear mask has no adjustment
        assertFalse(s.isIdentity)
        assertFalse(s.needsLow)
        val out = EffectMath.apply(src, w, h, 0, 0, w, h, s, null)
        assertTrue(ch(out[25 * w + 50], 0) > 140)
        assertEquals(100, ch(out[25 * w + 2], 0))
        // Split into two blocks gives the same pixels.
        val left = EffectMath.apply(src.copyOf(w * h / 2), w, h / 2, 0, 0, w, h, s, null)
        val right = EffectMath.apply(src.copyOf(w * h / 2), w, h / 2, 0, h / 2, w, h, s, null)
        assertEquals(out.toList(), (left + right).toList())
    }

    @Test
    fun localsLiveOnThePhotoLayerAndSurviveJson() {
        val m = LocalMask.newRadial(1.5f).copy(warmth = 20f)
        val photo = EditLayer(locals = listOf(m))
        assertFalse(photo.isEmpty)
        val scene = EditLayer(locals = listOf(m.copy(warmth = 90f)))
        assertEquals(listOf(m), resolve(scene, photo).locals)
        val back = EditJson.decodeFromString(EditLayer.serializer(), EditJson.encodeToString(EditLayer.serializer(), photo))
        assertEquals(photo, back)
        assertTrue(abs(m.bx * 1.5f - m.by) < 1e-6f)
    }

    @Test
    fun clampedAndMovedKeepTheMaskUsable() {
        val r = LocalMask(LocalKind.RADIAL, 0.5f, 0.5f, 0f, 9f, feather = 3f, exposure = 500f).clamped()
        assertEquals(LocalMath.MIN_RADIUS, r.bx)
        assertEquals(1.5f, r.by)
        assertEquals(1f, r.feather)
        assertEquals(100f, r.exposure)
        val lin = LocalMask.newLinear().moved(0.1f, 0.2f)
        assertTrue(abs(lin.ax - 0.6f) < 1e-6f && abs(lin.by - 0.7f) < 1e-6f)
        val rad = LocalMask.newRadial(1f).moved(0.1f, 0f)
        assertEquals(0.2f, rad.bx)
    }
}
