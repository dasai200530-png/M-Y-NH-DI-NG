package com.tetherlut.app.render

import com.tetherlut.edit.RestoreDot
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.LegRemap
import com.tetherlut.edit.beauty.SkinMasks
import com.tetherlut.edit.beauty.Vec2
import com.tetherlut.edit.beauty.WarpOp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

class BeautyShaderSourceTest {
    private val warp = BeautyShaderSource.WARP_FRAGMENT
    private val skin = BeautyShaderSource.SKIN_FRAGMENT

    /** Source without `//` comments (comment text must not count as use). */
    private fun code(src: String) = src.replace(Regex("//[^\n]*"), "")

    /** Function name -> body text (between its outer braces), found by brace matching. */
    private fun functions(src: String): Map<String, String> {
        val header = Regex("""\b\w+\s+(\w+)\s*\([^;{}()]*\)\s*\{""")
        val out = HashMap<String, String>()
        for (m in header.findAll(src)) {
            var depth = 1
            var i = m.range.last + 1
            while (i < src.length && depth > 0) {
                if (src[i] == '{') depth++ else if (src[i] == '}') depth--
                i++
            }
            out[m.groupValues[1]] = src.substring(m.range.last + 1, i - 1)
        }
        return out
    }

    /** Bodies of main() and of every function it calls, directly or not. */
    private fun reachableBodies(src: String): String {
        val fns = functions(code(src))
        val seen = LinkedHashSet<String>()
        val todo = ArrayDeque(listOf("main"))
        while (todo.isNotEmpty()) {
            val name = todo.removeFirst()
            if (!seen.add(name)) continue
            val body = fns[name] ?: continue
            for (other in fns.keys) if (other !in seen && Regex("""\b$other\s*\(""").containsMatchIn(body)) todo += other
        }
        assertTrue("Không tìm thấy void main()", "main" in fns)
        return seen.mapNotNull { fns[it] }.joinToString("\n")
    }

    private fun assertUsedFromMain(src: String, uniforms: List<String>) {
        val bodies = reachableBodies(src)
        val unused = uniforms.filterNot { Regex("""\b$it\b""").containsMatchIn(bodies) }
        assertTrue("Uniform không được dùng từ main(): $unused", unused.isEmpty())
    }

    private fun plan(
        ops: List<WarpOp> = emptyList(),
        masks: SkinMasks? = null,
        legs: LegRemap? = null,
        restores: List<RestoreDot> = emptyList(),
        clothes: Float = 0f,
        clothesRadiusNorm: Float = 0f,
    ) = BeautyPlan(
        ops, masks, 0f, 0f, FloatArray(0), FloatArray(0), 0.01f,
        legs = legs, restores = restores, clothes = clothes, clothesRadiusNorm = clothesRadiusNorm,
    )

    @Test
    fun `version la dong dau tien`() {
        assertTrue(warp.startsWith("#version 300 es\n"))
        assertTrue(skin.startsWith("#version 300 es\n"))
        assertTrue(BeautyShaderSource.VERTEX.startsWith("#version 300 es\n"))
    }

    @Test
    fun `khai bao du uniform`() {
        for (d in listOf(
            "uniform sampler2D uOpsTex;", "uniform sampler2D uRestoreTex;", "uniform int uOpCount;",
            "uniform int uRestoreCount;", "uniform vec4 uLeg;", "uniform int uHasLeg;", "uniform sampler2D uSrc;",
            "uniform sampler2D uPerson;", "uniform int uHasPerson;",
        )) {
            assertTrue("Thiếu khai báo (bóp lưới): $d", warp.contains(d))
        }
        for (d in listOf(
            "uniform sampler2D uSkin;", "uniform sampler2D uFaceId;", "uniform float uSmoothAll;",
            "uniform float uWhitenAll;", "uniform float uSmoothFace[6];", "uniform float uWhitenFace[6];",
            "uniform float uRadius;", "uniform sampler2D uWarp;", "uniform sampler2D uOpsTex;",
            "uniform sampler2D uRestoreTex;", "uniform int uOpCount;", "uniform int uRestoreCount;",
            "uniform vec4 uLeg;", "uniform int uHasLeg;", "uniform int uHasPerson;", "uniform sampler2D uClothesMask;",
            "uniform float uClothes;", "uniform float uClothesRadius;",
            "uniform sampler2D uPerson;", "uniform sampler2D uFaceWeight;",
            "uniform float uEvenAll;", "uniform float uEvenFace[6];", "uniform float uEvenRadius;",
        )) {
            assertTrue("Thiếu khai báo (da): $d", skin.contains(d))
        }
    }

    @Test
    fun `moi uniform duoc dung trong main hoac ham main goi`() {
        assertUsedFromMain(
            warp,
            listOf(
                "uSrc", "uSrcOrigin", "uImageSize", "uOpsTex", "uOpCount", "uPerson", "uHasPerson",
                "uRestoreTex", "uRestoreCount", "uLeg", "uHasLeg",
            ),
        )
        assertUsedFromMain(
            skin,
            listOf(
                "uWarp", "uWarpOrigin", "uImageSize", "uSkin", "uFaceId", "uSmoothAll", "uWhitenAll",
                "uSmoothFace", "uWhitenFace", "uRadius", "uOpsTex", "uOpCount", "uPerson", "uFaceWeight",
                "uRestoreTex", "uRestoreCount", "uLeg", "uHasLeg", "uHasPerson", "uClothesMask", "uClothes",
                "uClothesRadius", "uTeeth", "uEyes", "uHasFeatures", "uTeethAll", "uEyesAll", "uTeethFace",
                "uEyesFace", "uEvenAll", "uEvenFace", "uEvenRadius",
            ),
        )
    }

    @Test
    fun `rang mat co uniform va ham rieng`() {
        for (d in listOf(
            "uniform sampler2D uTeeth;", "uniform sampler2D uEyes;", "uniform int uHasFeatures;",
            "uniform float uTeethFace[6];", "uniform float uEyesFace[6];",
        )) {
            assertTrue("Thiếu khai báo: $d", skin.contains(d))
        }
        assertTrue(skin.indexOf("float luma3(") < skin.indexOf("vec3 teethFix("))
        assertTrue(skin.contains("TEETH_YELLOW").not())
    }

    @Test
    fun `co hang so cong thuc lam dep`() {
        for (c in listOf("0.95", "0.35", "0.85", "0.18", "0.04", "0.08", "0.05", "0.6")) {
            assertTrue("Thiếu hằng $c", Regex("""(?<![\d.])${Regex.escape(c)}(?!\d)""").containsMatchIn(skin))
        }
    }

    @Test
    fun `16 diem lay mau la hang so, goc 22,5 do, khong tinh luong giac tung diem anh`() {
        assertTrue(skin.contains("const vec2 TAPS[16] = vec2[16]("))
        val taps = BeautyShaderSource.TAPS
        assertEquals(32, taps.size)
        // Tap 8 = radius 1 at 22.5 degrees, tap 1 = radius 0.5 at 45 degrees (radian equivalents of the formula).
        assertEquals(cos(22.5 * PI / 180).toFloat(), taps[16], 0f)
        assertEquals(sin(22.5 * PI / 180).toFloat(), taps[17], 0f)
        assertEquals((0.5 * cos(PI / 4)).toFloat(), taps[2], 0f)
        for (n in 0 until 16) {
            assertTrue("Thiếu điểm $n", skin.contains("vec2(${taps[2 * n]}, ${taps[2 * n + 1]})"))
        }
        val bodies = reachableBodies(skin)
        for (f in listOf("sin", "cos", "radians")) {
            assertFalse("Không được gọi $f() mỗi điểm ảnh", Regex("""\b$f\s*\(""").containsMatchIn(bodies))
        }
    }

    @Test
    fun `lay mau thu cong bang texelFetch, khong loc phan cung`() {
        val w = reachableBodies(warp)
        val s = reachableBodies(skin)
        assertTrue(Regex("""texelFetch\s*\(\s*uSrc\b""").containsMatchIn(w))
        assertFalse(Regex("""texture\s*\(\s*uSrc\b""").containsMatchIn(w))
        assertTrue(Regex("""texelFetch\s*\(\s*uWarp\b""").containsMatchIn(s))
        assertFalse(Regex("""texture\s*\(\s*uWarp\b""").containsMatchIn(s))
        assertTrue(Regex("""texelFetch\s*\(\s*uFaceId\b""").containsMatchIn(s))
    }

    @Test
    fun `luot bop luoi khong lam min, luot da khong lay mau nguon o vi tri bop`() {
        assertFalse(warp.contains("uSkin"))
        assertFalse(warp.contains("uFaceWeight"))
        assertFalse(warp.contains("uClothes"))
        // B reads the warped colour at its own pixel; the displacement only moves its mask lookups.
        assertFalse(skin.contains("uSrc"))
        val main = functions(code(skin)).getValue("main")
        assertTrue(Regex("""vec3\s+c\s*=\s*warpTexel\s*\(\s*g\s*\)""").containsMatchIn(main))
    }

    @Test
    fun `hai luot dung cung cac ham anh xa nguoc`() {
        for (f in listOf("displacement", "legInverse", "restoreAt", "sourceDisplacement")) {
            assertEquals(f, functions(code(warp)).getValue(f), functions(code(skin)).getValue(f))
        }
    }

    @Test
    fun `khong con mang uniform uOps, phep bop doc tu texture bang texelFetch`() {
        for (src in listOf(warp, skin)) {
            assertFalse(src.contains("uOps["))
            assertFalse(Regex("""\buOps\b""").containsMatchIn(src))
            val fns = functions(code(src))
            assertTrue(Regex("""texelFetch\s*\(\s*uOpsTex\b""").containsMatchIn(fns.getValue("displacement")))
            assertTrue(Regex("""texelFetch\s*\(\s*uRestoreTex\b""").containsMatchIn(fns.getValue("restoreAt")))
            // Loops are bounded by the actual counts.
            assertTrue(fns.getValue("displacement").contains("i < uOpCount"))
            assertTrue(fns.getValue("restoreAt").contains("i < uRestoreCount"))
        }
    }

    @Test
    fun `thu tu anh xa nguoc muc 5 - kéo chân, người, khôi phục, phép bóp, dịch chân vào d y`() {
        val body = functions(code(warp)).getValue("sourceDisplacement")
        val iLeg = body.indexOf("legInverse(")
        val iPerson = body.indexOf("uPerson")
        val iRestore = body.indexOf("restoreAt(")
        val iDisp = body.indexOf("displacement(")
        val iShift = body.indexOf("d.y += shift")
        assertTrue(iLeg in 0 until iPerson && iPerson < iDisp && iDisp < iRestore && iRestore < iShift)
        assertTrue(body.contains("1.0 - restoreAt("))
        // Same as the CPU: person read at p1 (the centre c after the leg remap), not at p.
        assertTrue(Regex("""texture\s*\(\s*uPerson\s*,\s*c\s*/""").containsMatchIn(body))
    }

    @Test
    fun `chi nguoi bi bop luoi`() {
        val main = functions(code(warp)).getValue("main")
        assertTrue(Regex("""cubicSrc\s*\(\s*p\s*\+\s*sourceDisplacement\s*\(\s*p\s*\)""").containsMatchIn(main))
        assertTrue(Regex("""texture\s*\(\s*uPerson""").containsMatchIn(functions(code(warp)).getValue("sourceDisplacement")))
    }

    @Test
    fun `mat na da doc o vi tri nguon q = p + d`() {
        val main = functions(code(skin)).getValue("main")
        assertTrue(Regex("""vec2\s+d\s*=\s*sourceDisplacement\s*\(\s*p\s*\)""").containsMatchIn(main))
        assertTrue(Regex("""vec2\s+uv\s*=\s*\(\s*p\s*\+\s*d\s*\+\s*0\.5\s*\)""").containsMatchIn(main))
        for (s in listOf("uSkin", "uFaceWeight")) {
            assertTrue("$s phải đọc tại uv", Regex("""texture\s*\(\s*$s\s*,\s*uv\s*\)""").containsMatchIn(main))
        }
        assertTrue(Regex("""floor\s*\(\s*uv\s*\*""").containsMatchIn(main))
        // Per-face value feathered by the weight.
        assertTrue(main.contains("uSmoothAll + (uSmoothFace[id - 1] - uSmoothAll) * fw"))
        assertTrue(main.contains("uWhitenAll + (uWhitenFace[id - 1] - uWhitenAll) * fw"))
    }

    @Test
    fun `la ao sau min trang da, tap tu anh da bop, tam diem la mau sau da`() {
        val main = functions(code(skin)).getValue("main")
        assertTrue(Regex("""texture\s*\(\s*uClothesMask\s*,\s*uv\s*\)""").containsMatchIn(main))
        val iSkin = main.indexOf("whitenSkin(")
        val iClothes = main.lastIndexOf("bilateralMean(")
        assertTrue("là áo phải sau mịn/trắng da", iSkin in 0 until iClothes)
        assertTrue(main.contains("CLOTHES_GAIN * uClothes * cm"))
        assertTrue(Regex("""bilateralMean\s*\(\s*g\s*,\s*c\s*,\s*uClothesRadius""").containsMatchIn(main))
        // bilateralMean taps the warped image only.
        val taps = functions(code(skin)).getValue("bilateralMean")
        assertTrue(taps.contains("bilinearWarp("))
    }

    @Test
    fun `dong goi phep bop luoi thanh hai vec4`() {
        val ops = listOf(
            WarpOp.Scale(Vec2(10f, 20f), 5f, 0.25f),
            WarpOp.Move(Vec2(30f, 40f), 7f, Vec2(1.5f, -2f)),
        )
        val packed = BeautyShaderSource.packOps(ops)
        assertArrayEquals(
            floatArrayOf(
                10f, 20f, 5f, 0f, 0.25f, 0f, 0f, 0f,
                30f, 40f, 7f, 1f, 1.5f, -2f, 0f, 0f,
            ),
            packed, 0f,
        )
    }

    @Test
    fun `gia tri tung mat dem bang gia tri Tat ca`() {
        val v = BeautyShaderSource.faceValues(floatArrayOf(10f, 20f), all = 55f)
        assertEquals(BeautyShaderSource.MAX_FACES, v.size)
        assertArrayEquals(floatArrayOf(10f, 20f, 55f, 55f, 55f, 55f), v, 0f)
    }

    @Test
    fun `gioi han uniform khop voi shader`() {
        assertEquals(256, BeautyShaderSource.MAX_OPS)
        assertEquals(256, BeautyShaderSource.MAX_RESTORES)
        assertEquals(6, BeautyShaderSource.MAX_FACES)
    }

    @Test
    fun `tong phep qua 256 bi tu choi`() {
        val ops = List(257) { WarpOp.Scale(Vec2(0.5f, 0.5f), 0.1f, 0.1f) }
        val e = runCatching { BeautyUniforms(plan(ops), 100, 100) }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException)
        assertEquals(256, BeautyUniforms(plan(ops.take(256)), 100, 100).opCount)
    }

    @Test
    fun `uniform keo chan, khoi phuc, la ao theo pixel anh dang dung`() {
        val ops = listOf(WarpOp.Scale(Vec2(0.5f, 0.5f), 0.1f, 0.1f))
        val m = SkinMasks(2, 2, ByteArray(4), ByteArray(4), ByteArray(4), ByteArray(4), byteArrayOf(0, 0, 0, 255.toByte()))
        val p = plan(
            ops, m, LegRemap(0.5f, 0.9f, 1.1f), listOf(RestoreDot(0.25f, 0.5f, 0.05f)), 0.8f, 0.012f,
        )
        val u = BeautyUniforms(p, 200, 100)
        assertTrue(u.hasLeg)
        assertArrayEquals(floatArrayOf(0.5f * 100, 0.9f * 100, 1.1f, 100f), u.leg, 0f)
        assertEquals(1, u.restoreCount)
        // Dots in pixels: (cx*w, cy*h, r*L) with L = max(w, h).
        assertArrayEquals(floatArrayOf(50f, 50f, 10f, 0f), u.restores, 1e-4f)
        assertTrue(u.hasClothes)
        assertEquals(0.8f, u.clothes, 0f)
        assertEquals(0.012f * 200, u.clothesRadius, 1e-5f)
        assertTrue(u.hasWarp)
        assertFalse(u.hasSkin)
        assertTrue(u.warpPad >= ceil(0.012 * 200).toInt() + 1)
        // Restore dots do nothing without ops: they are not sent.
        val u2 = BeautyUniforms(plan(legs = LegRemap(0.5f, 0.9f, 1.1f), restores = p.restores), 200, 100)
        assertEquals(0, u2.restoreCount)
        assertTrue(u2.hasWarp)
        assertFalse(u2.hasClothes)
    }

    @Test
    fun `deu mau da theo mat, ban kinh va vien du doc`() {
        val m = SkinMasks(2, 2, ByteArray(4) { 255.toByte() }, ByteArray(4), ByteArray(4), ByteArray(4))
        val p = BeautyPlan(
            emptyList(), m, 0f, 0f, FloatArray(0), FloatArray(0), 0.01f, evenAll = 20f, evenFace = floatArrayOf(70f),
        )
        val u = BeautyUniforms(p, 200, 100)
        assertTrue(u.hasSkin && u.hasPassB && u.hasEven)
        assertArrayEquals(floatArrayOf(70f, 20f, 20f, 20f, 20f, 20f), u.evenFace, 0f)
        assertEquals(p.evenRadiusPx(200, 100), u.evenRadius, 0f)
        assertTrue(u.warpPad >= ceil(u.evenRadius).toInt() + 1)
        assertTrue(u.warpPad <= p.marginPx(200, 100))
        for (name in listOf("EVEN_SIGMA", "EVEN_MAX")) assertTrue(skin.contains("const float $name = 0."))
    }

    @Test
    fun `ke hoach cu khong dung them`() {
        val ops = listOf(WarpOp.Scale(Vec2(0.5f, 0.5f), 0.1f, 0.1f))
        val u = BeautyUniforms(plan(ops), 100, 100)
        assertFalse(u.hasLeg)
        assertEquals(0, u.restoreCount)
        assertFalse(u.hasClothes)
        assertTrue(u.hasWarp)
    }
}
