package com.tetherlut.edit.effects

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.PersonMask
import com.tetherlut.edit.beauty.Vec2
import com.tetherlut.edit.beauty.WarpOp
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EffectMathTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun ch(c: Int, s: Int) = (c shr s) and 0xFF

    private fun settings(vararg v: Pair<Adjust, Float>) = EffectSettings.from(EditParams(null, mapOf(*v)))

    private fun low(px: IntArray, w: Int, h: Int, s: EffectSettings, person: FloatArray? = null): EffectLow {
        val img = EffectMath.downscale(w, h) { y, out -> System.arraycopy(px, y * w, out, 0, w) }
        return EffectMath.buildLow(img, s, person)
    }

    private fun gray(w: Int, h: Int, v: Int) = IntArray(w * h) { rgb(v, v, v) }

    private fun noisy(w: Int, h: Int, seed: Int): IntArray {
        val rnd = Random(seed)
        return IntArray(w * h) { rgb(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256)) }
    }

    @Test
    fun defaultSettingsAreIdentityAndApplyReturnsSameImage() {
        val s = EffectSettings.from(EditParams.DEFAULT)
        assertTrue(s.isIdentity)
        assertFalse(s.needsLow)
        val src = noisy(20, 10, 1)
        assertContentEquals(src, EffectMath.apply(src, 20, 10, 0, 0, 20, 10, s, null))
    }

    @Test
    fun identityIgnoresSplitHuesAndNeedsLowOnlyForBlurEffects() {
        assertTrue(settings(Adjust.SPLIT_SHADOW_HUE to 10f, Adjust.SPLIT_HIGHLIGHT_HUE to 300f, Adjust.BW_TONE to 50f).isIdentity)
        assertFalse(settings(Adjust.GRAIN to 1f).isIdentity)
        assertFalse(settings(Adjust.VIGNETTE to -5f).isIdentity)
        assertFalse(settings(Adjust.GRAIN to 50f, Adjust.VIGNETTE to 5f, Adjust.BW to 5f).needsLow)
        for (a in listOf(Adjust.BG_BLUR, Adjust.BLOOM, Adjust.HALATION)) assertTrue(settings(a to 10f).needsLow)
    }

    @Test
    fun vignetteKeepsCentreAndDarkensCorner() {
        val n = 200
        val src = gray(n, n, 128)
        val out = EffectMath.apply(src, n, n, 0, 0, n, n, settings(Adjust.VIGNETTE to 100f), null)
        assertEquals(128, ch(out[100 * n + 100], 0))
        val expected = 0.5f * (1f - 0.65f) * 255f
        assertTrue(abs(ch(out[0], 0) - expected) <= 1f, "corner ${ch(out[0], 0)} vs $expected")
        assertEquals(255, out[0] ushr 24)
    }

    @Test
    fun negativeVignetteBrightensCorner() {
        val n = 100
        val out = EffectMath.apply(gray(n, n, 100), n, n, 0, 0, n, n, settings(Adjust.VIGNETTE to -100f), null)
        assertTrue(ch(out[0], 0) > 100 + 20)
        assertEquals(100, ch(out[50 * n + 50], 0))
    }

    private fun stats(px: IntArray): Pair<Double, Double> {
        val v = px.map { ch(it, 0) / 255.0 }
        val mean = v.average()
        val sd = sqrt(v.sumOf { (it - mean) * (it - mean) } / v.size)
        return mean to sd
    }

    @Test
    fun grainOnFlatGrayKeepsMeanAndAddsSpread() {
        val w = 1600
        val h = 64
        val out = EffectMath.apply(gray(w, h, 128), w, h, 0, 0, w, h, settings(Adjust.GRAIN to 100f), null)
        val (mean, sd) = stats(out)
        assertTrue(abs(mean - 128 / 255.0) <= 2 / 255.0, "mean $mean")
        assertTrue(sd > 0.0, "sd $sd")
    }

    @Test
    fun grainSpreadIsSimilarAtDifferentResolutions() {
        val s = settings(Adjust.GRAIN to 100f)
        val a = EffectMath.apply(gray(1600, 64, 128), 1600, 64, 0, 0, 1600, 64, s, null)
        val b = EffectMath.apply(gray(3200, 64, 128), 3200, 64, 0, 0, 3200, 64, s, null)
        val ratio = stats(b).second / stats(a).second
        assertTrue(ratio in 0.5..2.0, "ratio $ratio")
    }

    @Test
    fun blocksStitchToTheWholeImageByteForByte() {
        val w = 60
        val h = 40
        val src = noisy(w, h, 3)
        val s = settings(
            Adjust.GRAIN to 40f, Adjust.VIGNETTE to 30f, Adjust.LIGHT_LEAK to 50f, Adjust.BG_BLUR to 70f, Adjust.BLOOM to 60f,
            Adjust.HALATION to 80f, Adjust.BW to 40f, Adjust.BW_TONE to 20f, Adjust.SPLIT_AMOUNT to 60f,
        )
        val person = FloatArray(w * h) { if ((it % w) < w / 2) 1f else 0f }
        val lw = EffectMath.downscale(w, h) { y, out -> System.arraycopy(src, y * w, out, 0, w) }
        val lowImg = EffectMath.buildLow(lw, s, person)
        assertNotNull(lowImg.bg1)
        val whole = EffectMath.apply(src, w, h, 0, 0, w, h, s, lowImg)
        val half = w / 2
        fun block(x0: Int, bw: Int): IntArray {
            val px = IntArray(bw * h) { src[(it / bw) * w + x0 + it % bw] }
            return EffectMath.apply(px, bw, h, x0, 0, w, h, s, lowImg)
        }
        val left = block(0, half)
        val right = block(half, w - half)
        val joined = IntArray(w * h) { if (it % w < half) left[(it / w) * half + it % w] else right[(it / w) * (w - half) + (it % w - half)] }
        assertContentEquals(whole, joined)
        // A vertical split with a different origin behaves the same.
        val top = IntArray(w * 15) { src[it] }
        val topOut = EffectMath.apply(top, w, 15, 0, 0, w, h, s, lowImg)
        assertContentEquals(whole.copyOfRange(0, w * 15), topOut)
        val bottom = IntArray(w * 25) { src[w * 15 + it] }
        assertContentEquals(whole.copyOfRange(w * 15, w * h), EffectMath.apply(bottom, w, 25, 0, 15, w, h, s, lowImg))
    }

    @Test
    fun downscaleAveragesCellsOfLongEdge512() {
        val w = 1000
        val h = 500
        val src = IntArray(w * h) { rgb((it % w) % 256, (it / w) % 256, ((it % w) * 7 + (it / w) * 3) % 256) }
        val img = EffectMath.downscale(w, h) { y, out -> System.arraycopy(src, y * w, out, 0, w) }
        assertEquals(512, img.w)
        assertEquals(256, img.h)
        assertEquals(img.w * img.h * 3, img.rgb.size)
        for ((lx, ly) in listOf(0 to 0, 100 to 50, 511 to 255, 256 to 128)) {
            var sr = 0.0
            var sg = 0.0
            var sb = 0.0
            var n = 0
            for (y in 0 until h) {
                if ((((y + 0.5) * 256.0 / h).toInt()) != ly) continue
                for (x in 0 until w) {
                    if ((((x + 0.5) * 512.0 / w).toInt()) != lx) continue
                    val p = src[y * w + x]
                    sr += ch(p, 16); sg += ch(p, 8); sb += ch(p, 0); n++
                }
            }
            val o = 3 * (ly * 512 + lx)
            assertEquals(sr / n / 255.0, img.rgb[o].toDouble(), 1e-4)
            assertEquals(sg / n / 255.0, img.rgb[o + 1].toDouble(), 1e-4)
            assertEquals(sb / n / 255.0, img.rgb[o + 2].toDouble(), 1e-4)
        }
    }

    @Test
    fun downscaleSmallImageKeepsSize() {
        val src = noisy(30, 20, 4)
        val img = EffectMath.downscale(30, 20) { y, out -> System.arraycopy(src, y * 30, out, 0, 30) }
        assertEquals(30, img.w)
        assertEquals(20, img.h)
        assertEquals(ch(src[0], 16) / 255f, img.rgb[0], 1e-6f)
    }

    @Test
    fun buildLowWithoutPersonHasNoBackgroundPlanes() {
        val src = noisy(40, 30, 5)
        val s = settings(Adjust.BG_BLUR to 60f, Adjust.BLOOM to 50f, Adjust.HALATION to 50f)
        val l = low(src, 40, 30, s, null)
        assertNull(l.bg1)
        assertNull(l.bg2)
        assertNull(l.bgWeight)
        assertNotNull(l.bloom)
        assertNotNull(l.halo)
        assertEquals(40 * 30 * 3, l.bloom!!.size)
        assertEquals(40 * 30, l.halo!!.size)
    }

    @Test
    fun buildLowBuildsOnlyNeededPlanes() {
        val src = noisy(40, 30, 6)
        val person = FloatArray(40 * 30) { 0.5f }
        val l = low(src, 40, 30, settings(Adjust.BG_BLUR to 30f), person)
        assertNotNull(l.bg1)
        assertNull(l.bg2)
        assertNotNull(l.bgWeight)
        assertNull(l.bloom)
        assertNull(l.halo)
        assertNotNull(low(src, 40, 30, settings(Adjust.BG_BLUR to 80f), person).bg2)
        val none = low(src, 40, 30, settings(Adjust.GRAIN to 30f), person)
        assertNull(none.bg1)
        assertNull(none.bloom)
    }

    @Test
    fun backgroundBlurKeepsPersonPixelsAndChangesBackground() {
        val w = 40
        val h = 40
        val src = IntArray(w * h) { if (((it % w) + (it / w)) % 2 == 0) rgb(250, 250, 250) else rgb(10, 10, 10) }
        val person = FloatArray(w * h) { if (it % w < w / 2) 1f else 0f }
        val s = settings(Adjust.BG_BLUR to 100f)
        val out = EffectMath.apply(src, w, h, 0, 0, w, h, s, low(src, w, h, s, person))
        var changed = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (x < w / 2) assertEquals(src[y * w + x], out[y * w + x], "person pixel $x,$y")
                else if (x > w / 2 + 3 && out[y * w + x] != src[y * w + x]) changed++
            }
        }
        assertTrue(changed > 100, "changed $changed")
    }

    @Test
    fun bwWithZeroToneGivesGray() {
        val src = noisy(20, 20, 7)
        val out = EffectMath.apply(src, 20, 20, 0, 0, 20, 20, settings(Adjust.BW to 100f), null)
        for (p in out) {
            assertEquals(ch(p, 16), ch(p, 8))
            assertEquals(ch(p, 8), ch(p, 0))
        }
    }

    @Test
    fun bwToneWarmsMidGray() {
        val out = EffectMath.apply(gray(8, 8, 128), 8, 8, 0, 0, 8, 8, settings(Adjust.BW to 100f, Adjust.BW_TONE to 100f), null)
        assertTrue(ch(out[0], 16) > ch(out[0], 0))
    }

    @Test
    fun splitToningTintsShadowsAndHighlights() {
        val s = settings(Adjust.SPLIT_AMOUNT to 100f, Adjust.SPLIT_SHADOW_HUE to 0f, Adjust.SPLIT_HIGHLIGHT_HUE to 240f)
        val dark = EffectMath.apply(gray(4, 4, 20), 4, 4, 0, 0, 4, 4, s, null)[0]
        assertTrue(ch(dark, 16) > ch(dark, 0) + 5)
        val bright = EffectMath.apply(gray(4, 4, 235), 4, 4, 0, 0, 4, 4, s, null)[0]
        assertTrue(ch(bright, 0) > ch(bright, 16) + 3)
    }

    @Test
    fun lightLeakIsStrongerTopLeft() {
        val n = 100
        val out = EffectMath.apply(gray(n, n, 60), n, n, 0, 0, n, n, settings(Adjust.LIGHT_LEAK to 100f), null)
        val tl = out[25 * n + 5]
        val br = out[90 * n + 90]
        assertTrue(ch(tl, 16) > ch(br, 16) + 20)
        assertTrue(ch(tl, 16) > ch(tl, 0))   // warm: red above blue
    }

    @Test
    fun bloomAndHalationSpreadLightIntoDarkNeighbours() {
        val w = 60
        val h = 60
        val src = IntArray(w * h) { if (it % w in 28..31 && it / w in 28..31) rgb(255, 255, 255) else rgb(40, 40, 40) }
        for (a in listOf(Adjust.BLOOM, Adjust.HALATION)) {
            val s = settings(a to 100f)
            val out = EffectMath.apply(src, w, h, 0, 0, w, h, s, low(src, w, h, s))
            assertTrue(ch(out[30 * w + 24], 16) > 40, "$a near")
            assertEquals(40, ch(out[2 * w + 2], 16), "$a far")
        }
        val s = settings(Adjust.HALATION to 100f)
        val o = EffectMath.apply(src, w, h, 0, 0, w, h, s, low(src, w, h, s))[30 * w + 24]
        assertTrue(ch(o, 16) - 40 > ch(o, 0) - 40)   // halation is red-orange
    }

    @Test
    fun personLowShiftsMaskAlongMovePush() {
        val mw = 64
        val mask = PersonMask(mw, mw, ByteArray(mw * mw) { if (it % mw < mw / 2) 255.toByte() else 0 })
        val plain = EffectMath.personLow(mask, 64, 64, null)
        assertEquals(1f, plain[32 * 64 + 10], 1e-6f)
        assertEquals(0f, plain[32 * 64 + 33], 1e-6f)
        val move = WarpOp.Move(Vec2(0.5f, 0.5f), 0.3f, Vec2(0.1f, 0f))
        val plan = BeautyPlan(listOf(move), null, 0f, 0f, FloatArray(0), FloatArray(0), 0.01f)
        val moved = EffectMath.personLow(mask, 64, 64, plan)
        assertTrue(moved[32 * 64 + 33] > 0.9f, "moved ${moved[32 * 64 + 33]}")
        val identity = BeautyPlan(emptyList(), null, 0f, 0f, FloatArray(0), FloatArray(0), 0.01f)
        assertContentEquals(plain, EffectMath.personLow(mask, 64, 64, identity))
    }

    @Test
    fun personLowWorksOnAnyGridSize() {
        val mask = PersonMask(8, 8, ByteArray(64) { 255.toByte() })
        val v = EffectMath.personLow(mask, 30, 20, null)
        assertEquals(30 * 20, v.size)
        assertTrue(v.all { it == 1f })
    }

    /** Left half dark grey 80, right half light grey 170: the edge is the local contrast clarity works on. */
    private fun halves(w: Int, h: Int) = IntArray(w * h) { if (it % w < w / 2) rgb(80, 80, 80) else rgb(170, 170, 170) }

    @Test
    fun clarityRaisesLocalContrastAndNegativeLowersIt() {
        val w = 200
        val h = 40
        val src = halves(w, h)
        val sPlus = settings(Adjust.CLARITY to 100f)
        val sMinus = settings(Adjust.CLARITY to -100f)
        assertFalse(sPlus.isIdentity)
        assertTrue(sPlus.needsLow)
        assertTrue(sMinus.needsLow)
        val plus = EffectMath.apply(src, w, h, 0, 0, w, h, sPlus, low(src, w, h, sPlus))
        val minus = EffectMath.apply(src, w, h, 0, 0, w, h, sMinus, low(src, w, h, sMinus))
        val row = 20 * w
        val dark = row + w / 2 - 2
        val light = row + w / 2 + 1
        assertTrue(ch(plus[dark], 0) < 80, "dark side ${ch(plus[dark], 0)}")
        assertTrue(ch(plus[light], 0) > 170, "light side ${ch(plus[light], 0)}")
        assertTrue(ch(minus[dark], 0) > 80)
        assertTrue(ch(minus[light], 0) < 170)
        // Flat areas far from the edge barely move.
        assertTrue(abs(ch(plus[row + 2], 0) - 80) <= 2)
        // No low planes: clarity is skipped, the image is unchanged.
        assertContentEquals(src, EffectMath.apply(src, w, h, 0, 0, w, h, sPlus, null))
    }

    @Test
    fun dehazeDeepensHazyAreasAndKeepsWhite() {
        val w = 120
        val h = 60
        val hazy = rgb(150, 170, 190)
        val src = IntArray(w * h) { if (it % w == 5 && it / w == 5) rgb(255, 255, 255) else hazy }
        val s = settings(Adjust.DEHAZE to 100f)
        assertTrue(s.needsLow)
        val lo = low(src, w, h, s)
        assertNotNull(lo.haze)
        assertNull(lo.local)
        val out = EffectMath.apply(src, w, h, 0, 0, w, h, s, lo)
        val c = out[30 * w + 60]
        assertTrue(ch(c, 16) < 150 && ch(c, 8) < 170 && ch(c, 0) < 190, "hazy area should get deeper")
        // Saturation goes up: the gap between blue and red grows.
        assertTrue(ch(c, 0) - ch(c, 16) > 190 - 150)
        assertEquals(255, ch(out[5 * w + 5], 16))
    }

    @Test
    fun negativeDehazeAddsAVeilWithoutLowPlanes() {
        val s = settings(Adjust.DEHAZE to -100f)
        assertFalse(s.isIdentity)
        assertFalse(s.needsLow)
        val out = EffectMath.apply(gray(10, 10, 20), 10, 10, 0, 0, 10, 10, s, null)
        val expected = (20f / 255f + (0.92f - 20f / 255f) * 0.45f) * 255f
        assertTrue(abs(ch(out[0], 0) - expected) <= 1f, "${ch(out[0], 0)} vs $expected")
    }

    @Test
    fun effectPresetsKeepClarityAndDehaze() {
        val layer = com.tetherlut.edit.EditLayer().with(Adjust.CLARITY, 30f).with(Adjust.DEHAZE, 20f).with(Adjust.GRAIN, 50f)
        val out = EffectPresets.apply(layer, EffectPresets.all.first())
        val p = EditParams(null, out.values)
        assertEquals(30f, p[Adjust.CLARITY])
        assertEquals(20f, p[Adjust.DEHAZE])
        assertEquals(0f, p[Adjust.GRAIN])
    }
}
