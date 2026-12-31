package com.tetherlut.app.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectShaderSourceTest {
    private val frag = EffectShaderSource.FRAGMENT

    @Test
    fun `version la dong dau tien`() {
        assertTrue(frag.startsWith("#version 300 es\n"))
        assertTrue(EffectShaderSource.VERTEX.startsWith("#version 300 es\n"))
    }

    @Test
    fun `khai bao uniform cho moi truong cua EffectSettings`() {
        val fields = listOf(
            "uGrain", "uVignette", "uLightLeak", "uBgBlur", "uBloom", "uHalation", "uBw", "uBwTone",
            "uSplitAmount", "uSplitShadowHue", "uSplitHighlightHue", "uClarity", "uDehaze",
        )
        val missing = fields.filterNot { frag.contains("uniform float $it;") }
        assertTrue("Thiếu uniform: $missing", missing.isEmpty())
        // EffectSettings has these 13 slider fields plus the list of local masks.
        assertEquals(14, com.tetherlut.edit.effects.EffectSettings::class.java.declaredFields.count { it.name != "Companion" })
    }

    @Test
    fun `moi uniform duoc dung trong main`() {
        val body = frag.substringAfter("void main()", missingDelimiterValue = "")
        assertTrue("Không tìm thấy void main()", body.isNotEmpty())
        val names = listOf(
            "uGrain", "uVignette", "uLightLeak", "uBgBlur", "uBloom", "uHalation", "uBw", "uBwTone",
            "uSplitAmount", "uSplitShadowHue", "uSplitHighlightHue", "uOrigin", "uFull", "uSrc", "uClarity", "uDehaze",
            "uLowD", "uHasLocal", "uHasHaze",
        )
        val unused = names.filterNot { Regex("\\b$it\\b").containsMatchIn(body) }
        assertTrue("Uniform không dùng trong main(): $unused", unused.isEmpty())
    }

    @Test
    fun `co uOrigin uFull va cac mat phang ban nho`() {
        assertTrue(frag.contains("uniform ivec2 uOrigin;"))
        assertTrue(frag.contains("uniform ivec2 uFull;"))
        for (n in listOf("uLowA", "uLowB", "uLowC", "uLowD")) assertTrue(frag.contains("uniform sampler2D $n;"))
        for (n in listOf("uHasBg", "uHasBg2", "uHasBloom", "uHasHalo", "uHasLocal", "uHasHaze")) assertTrue(frag.contains("uniform int $n;"))
    }

    @Test
    fun `ham hash dung uint voi dung 3 hang so`() {
        assertTrue(frag.contains("uint hashCell(int ix, int iy)"))
        val consts = Regex("0x[0-9a-fA-F]+u").findAll(frag).map { it.value.lowercase() }.toList()
        assertEquals(listOf("0x8da6b343u", "0xd8163841u", "0x5bd1e995u"), consts)
        assertTrue(frag.contains("h ^= h >> 13u;"))
        assertTrue(frag.contains("h ^= h >> 15u;"))
    }

    @Test
    fun `moi buoc 1 den 9 co chu thich theo dung thu tu`() {
        var last = -1
        for (n in 1..9) {
            val at = Regex("// Step $n[:a-z]").find(frag)?.range?.first ?: -1
            assertTrue("Thiếu chú thích Step $n", at >= 0)
            assertTrue("Step $n sai thứ tự", at > last)
            last = at
        }
    }

    @Test
    fun `lay mau ban nho bang texelFetch tu tinh khong dung texture`() {
        assertTrue(frag.contains("sampleLow(uLowA"))
        assertTrue(frag.contains("texelFetch(t, ivec2(x0, y0), 0)"))
        assertTrue(!Regex("\\btexture\\(").containsMatchIn(frag))
        assertTrue(frag.contains("- 0.5, 0.0, float(sz.x - 1)"))
    }

    @Test
    fun `buoc 0 ro net va khu mo dung truoc buoc 1 va khong con bien kotlin`() {
        val a = frag.indexOf("// Step 0a:")
        val b = frag.indexOf("// Step 0b:")
        val one = frag.indexOf("// Step 1:")
        assertTrue(a in 0 until b && b < one)
        assertTrue(!frag.contains("\${"))
        assertTrue(frag.contains("${com.tetherlut.edit.effects.EffectMath.DEHAZE_GAIN} * sHaze"))
    }

    @Test
    fun `buoc 0c chinh cuc bo nam giua khu mo va xoa phong`() {
        val b = frag.indexOf("// Step 0b:")
        val c = frag.indexOf("// Step 0c:")
        val one = frag.indexOf("// Step 1:")
        assertTrue(b in 0 until c && c < one)
        for (u in listOf(
            "uniform int uLocalCount;", "uniform int uLocalKind[4];", "uniform vec4 uLocalGeom[4];",
            "uniform float uLocalFeather[4];", "uniform int uLocalInvert[4];", "uniform vec4 uLocalAdj[4];",
            "uniform vec2 uLocalRot[4];", "uniform vec4 uLocalCol[4];", "uniform vec3 uLocalTone[4];", "uniform sampler2D uLocalTex;",
        )) assertTrue(u, frag.contains(u))
        assertEquals(4, com.tetherlut.edit.effects.LocalMath.MAX_LOCALS)
        // Số hình trong shader là thứ tự của LocalKind.
        assertEquals("RADIAL,LINEAR,RECT,DIAMOND,BAND,DRAWN", com.tetherlut.edit.effects.LocalKind.entries.joinToString(","))
        assertTrue(frag.indexOf("float localWeight(") < frag.indexOf("void main()"))
        assertTrue(frag.indexOf("vec3 localApply(") < frag.indexOf("void main()"))
    }
}
