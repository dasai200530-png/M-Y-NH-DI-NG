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

    @Test fun failedImportKeepsPreviousMusic() {
        val c = cache()
        val first = c.copyMusic("old".byteInputStream(), "mp3")
        try {
            c.copyMusic("toolongdata".byteInputStream(), "wav", maxBytes = 3)
            org.junit.Assert.fail("expected VideoError")
        } catch (e: VideoError) {
        }
        assertTrue(first.exists())
        assertTrue(first.readText() == "old")
        assertFalse(File(c.musicDir, "current.wav").exists())
        assertFalse(File(c.musicDir, "import.part").exists())
    }

    @Test fun successfulImportRemovesOlderOtherExtension() {
        val c = cache()
        val first = c.copyMusic("old".byteInputStream(), "mp3")
        val second = c.copyMusic("new".byteInputStream(), "wav")
        assertFalse(first.exists())
        assertTrue(second.readText() == "new")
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
