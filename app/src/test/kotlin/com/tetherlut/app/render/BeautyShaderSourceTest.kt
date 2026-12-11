package com.tetherlut.app.render

import com.tetherlut.edit.beauty.Vec2
import com.tetherlut.edit.beauty.WarpOp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BeautyShaderSourceTest {
    private val fragment = BeautyShaderSource.FRAGMENT

    /** Fragment source without `//` comments (comment text must not count as use). */
    private val code = fragment.replace(Regex("//[^\n]*"), "")

    private val uniforms = listOf(
        "uOps", "uOpCount", "uSkin", "uFaceId", "uSmoothAll", "uWhitenAll",
        "uSmoothFace", "uWhitenFace", "uRadius", "uImageSize", "uSrcOrigin", "uSrc",
    )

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
    private fun reachableBodies(): List<String> {
        val fns = functions(code)
        val seen = LinkedHashSet<String>()
        val todo = ArrayDeque(listOf("main"))
        while (todo.isNotEmpty()) {
            val name = todo.removeFirst()
            if (!seen.add(name)) continue
            val body = fns[name] ?: continue
            for (other in fns.keys) if (other !in seen && Regex("""\b$other\s*\(""").containsMatchIn(body)) todo += other
        }
        return seen.mapNotNull { fns[it] }
    }

    @Test
    fun `version la dong dau tien`() {
        assertTrue(fragment.startsWith("#version 300 es\n"))
        assertTrue(BeautyShaderSource.VERTEX.startsWith("#version 300 es\n"))
    }

    @Test
    fun `khai bao du uniform`() {
        for (d in listOf(
            "uniform vec4 uOps[128];", "uniform int uOpCount;", "uniform sampler2D uSkin;",
            "uniform sampler2D uFaceId;", "uniform float uSmoothAll;", "uniform float uWhitenAll;",
            "uniform float uSmoothFace[6];", "uniform float uWhitenFace[6];", "uniform float uRadius;",
        )) {
            assertTrue("Thiếu khai báo: $d", fragment.contains(d))
        }
    }

    @Test
    fun `moi uniform duoc dung trong main hoac ham main goi`() {
        assertTrue("Không tìm thấy void main()", fragment.contains("void main()"))
        val bodies = reachableBodies()
        val unused = uniforms.filterNot { u -> bodies.any { Regex("""\b$u\b""").containsMatchIn(it) } }
        assertTrue("Uniform không được dùng từ main(): $unused", unused.isEmpty())
    }

    @Test
    fun `co hang so cong thuc lam dep`() {
        for (c in listOf("0.85", "0.18", "0.04", "0.08", "22.5")) {
            assertTrue("Thiếu hằng $c", Regex("""(?<![\d.])${Regex.escape(c)}(?!\d)""").containsMatchIn(fragment))
        }
    }

    @Test
    fun `lay mau nguon thu cong bang texelFetch va ma mat gan nhat`() {
        val bodies = reachableBodies().joinToString("\n")
        assertTrue(Regex("""texelFetch\s*\(\s*uSrc\b""").containsMatchIn(bodies))
        assertTrue(Regex("""texelFetch\s*\(\s*uFaceId\b""").containsMatchIn(bodies))
        assertTrue("Nguồn không được lọc bằng phần cứng", !Regex("""texture\s*\(\s*uSrc\b""").containsMatchIn(bodies))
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
        assertTrue(fragment.contains("uniform vec4 uOps[${2 * BeautyShaderSource.MAX_OPS}];"))
    }
}
