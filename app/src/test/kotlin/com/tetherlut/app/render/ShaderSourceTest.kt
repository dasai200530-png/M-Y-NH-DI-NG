package com.tetherlut.app.render

import com.tetherlut.edit.Adjust
import org.junit.Assert.assertTrue
import org.junit.Test

class ShaderSourceTest {
    private val fragment = ShaderSource.FRAGMENT

    /** LUT_STRENGTH -> uLutStrength (derived here independently of the production helper). */
    private fun expectedUniform(a: Adjust): String =
        "u" + a.name.lowercase().split('_').joinToString("") { part -> part.replaceFirstChar { it.uppercase() } }

    @Test
    fun `shader khai bao uniform cho moi muc Adjust`() {
        val missing = Adjust.entries.map(::expectedUniform).filterNot { fragment.contains("uniform float $it;") }
        assertTrue("Thiếu uniform: $missing", missing.isEmpty())
    }

    @Test
    fun `ten uniform dung dang camelCase`() {
        assertTrue(fragment.contains("uniform float uExposure;"))
        assertTrue(fragment.contains("uniform float uLutStrength;"))
        assertTrue(fragment.contains("uniform float uNoiseReduction;"))
    }

    @Test
    fun `shader co LUT 3D va cong tac LUT`() {
        assertTrue(fragment.contains("uniform int uHasLut;"))
        assertTrue(fragment.contains("sampler3D"))
    }

    @Test
    fun `shader co nguong sRGB chuan`() {
        assertTrue(fragment.contains("0.04045"))
        assertTrue(fragment.contains("0.0031308"))
    }

    @Test
    fun `version la dong dau tien`() {
        assertTrue(fragment.startsWith("#version 300 es\n"))
        assertTrue(ShaderSource.VERTEX.startsWith("#version 300 es\n"))
    }
}
