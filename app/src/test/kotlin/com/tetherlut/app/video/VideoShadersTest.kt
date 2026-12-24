package com.tetherlut.app.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoShadersTest {
    @Test
    fun fragmentSamplesTextureTimesAlpha() {
        assertTrue(VideoShaders.FRAGMENT.contains("texture2D(uTex, vUv) * uAlpha"))
        assertTrue(VideoShaders.FRAGMENT.contains("precision mediump float"))
        // Chớp sáng không được vượt alpha (màu nhân sẵn alpha), nếu không ảnh mờ sẽ bị cháy.
        assertTrue(VideoShaders.FRAGMENT.contains("min(c.rgb * uGain, vec3(c.a))"))
    }

    @Test
    fun glslEs100Only() {
        assertFalse(VideoShaders.VERTEX.contains("#version 300"))
        assertFalse(VideoShaders.FRAGMENT.contains("#version 300"))
    }

    @Test
    fun vertexDeclaresAttributes() {
        assertTrue(VideoShaders.VERTEX.contains("aPos"))
        assertTrue(VideoShaders.VERTEX.contains("aUv"))
    }
}
