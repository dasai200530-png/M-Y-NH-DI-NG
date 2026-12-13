package com.tetherlut.app.video

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VideoCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun cache() = VideoCache(File(tmp.root, "video"))

    @Test fun sweepKeepsOnlyKeep() {
        val c = cache()
        val a = c.newJobDir().also { File(it, "x.jpg").writeText("1") }
        val b = c.newJobDir().also { File(it, "y.jpg").writeText("2") }
        c.sweep(keep = b)
        assertFalse(a.exists())
        assertTrue(File(b, "y.jpg").exists())
    }

    @Test fun sweepAllLeavesMusic() {
        val c = cache()
        val a = c.newJobDir()
        val b = c.newJobDir()
        c.musicDir.mkdirs()
        val m = File(c.musicDir, "current.mp3").also { it.writeText("m") }
        c.sweep()
        assertFalse(a.exists())
        assertFalse(b.exists())
        assertTrue(m.exists())
    }
}
