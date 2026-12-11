package com.tetherlut.app.render

import com.tetherlut.edit.beauty.Vec2
import com.tetherlut.edit.beauty.WarpOp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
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

    @Test
    fun `version la dong dau tien`() {
        assertTrue(warp.startsWith("#version 300 es\n"))
        assertTrue(skin.startsWith("#version 300 es\n"))
        assertTrue(BeautyShaderSource.VERTEX.startsWith("#version 300 es\n"))
    }

    @Test
    fun `khai bao du uniform`() {
        for (d in listOf("uniform vec4 uOps[128];", "uniform int uOpCount;", "uniform sampler2D uSrc;")) {
            assertTrue("Thiếu khai báo (bóp lưới): $d", warp.contains(d))
        }
        for (d in listOf(
            "uniform sampler2D uSkin;", "uniform sampler2D uFaceId;", "uniform float uSmoothAll;",
            "uniform float uWhitenAll;", "uniform float uSmoothFace[6];", "uniform float uWhitenFace[6];",
            "uniform float uRadius;", "uniform sampler2D uWarp;",
        )) {
            assertTrue("Thiếu khai báo (da): $d", skin.contains(d))
        }
    }

    @Test
    fun `moi uniform duoc dung trong main hoac ham main goi`() {
        assertUsedFromMain(warp, listOf("uSrc", "uSrcOrigin", "uImageSize", "uOps", "uOpCount"))
        assertUsedFromMain(
            skin,
            listOf(
                "uWarp", "uWarpOrigin", "uImageSize", "uSkin", "uFaceId", "uSmoothAll", "uWhitenAll",
                "uSmoothFace", "uWhitenFace", "uRadius",
            ),
        )
    }

    @Test
    fun `co hang so cong thuc lam dep`() {
        for (c in listOf("0.85", "0.18", "0.04", "0.08")) {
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
    fun `luot bop luoi khong lam min, luot da khong bop luoi`() {
        assertFalse(warp.contains("uSkin"))
        assertFalse(skin.contains("uOps"))
        assertFalse(Regex("""\bdisplacement\s*\(""").containsMatchIn(skin))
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
        assertEquals(64, BeautyShaderSource.MAX_OPS)
        assertEquals(6, BeautyShaderSource.MAX_FACES)
        assertTrue(warp.contains("uniform vec4 uOps[${2 * BeautyShaderSource.MAX_OPS}];"))
    }
}
