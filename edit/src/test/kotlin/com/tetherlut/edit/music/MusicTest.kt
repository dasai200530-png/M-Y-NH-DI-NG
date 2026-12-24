package com.tetherlut.edit.music

import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MusicTest {
    private fun mono(pcm: ShortArray) = FloatArray(pcm.size / 2) { (pcm[2 * it] + pcm[2 * it + 1]) / 65536f }

    @Test
    fun everySongFillsItsLengthAndNeverClips() {
        assertEquals(Songs.all.size, Songs.all.map { it.id }.toSet().size)
        for (s in Songs.all) {
            val pcm = s.render(24_000)
            assertEquals(24 * Songs.RATE * 2, pcm.size, s.id)
            assertTrue(pcm.maxOf { abs(it.toInt()) } < 32_200, "${s.id} vỡ tiếng")
            // Không giây nào im bặt, và các bài to ngang nhau.
            val rms = (0 until 24).map { k ->
                var e = 0.0
                for (i in k * Songs.RATE * 2 until (k + 1) * Songs.RATE * 2) e += pcm[i].toDouble() * pcm[i]
                sqrt(e / (Songs.RATE * 2)) / 32768
            }
            assertTrue(rms.min() > 0.02, "${s.id} có đoạn im: $rms")
            assertTrue(rms.average() in 0.08..0.22, "${s.id} độ to ${rms.average()}")
            // Hai loa không lệch hẳn về một bên.
            var l = 0.0
            var r = 0.0
            for (i in pcm.indices step 2) {
                l += abs(pcm[i].toInt())
                r += abs(pcm[i + 1].toInt())
            }
            assertTrue(l / r in 0.7..1.4, "${s.id} trái/phải ${l / r}")
        }
    }

    @Test
    fun sameSongSameSound() {
        val s = Songs.all.first()
        assertContentEquals(s.render(3000), s.render(3000))
    }

    @Test
    fun wavHeaderMatchesData() {
        val wav = Songs.all.first().wav(1000)
        assertEquals(44 + Songs.RATE * 4, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals(2, wav[22].toInt())
    }

    @Test
    fun beatFinderHearsTheBeatOfEverySong() {
        for (s in Songs.all) {
            val found = assertNotNull(BeatFinder.find(mono(s.render(40_000)), Songs.RATE), s.id)
            // Nửa tempo hoặc gấp đôi tempo vẫn là đúng phách.
            val ratio = listOf(0.5, 1.0, 2.0).minBy { abs(found.bpm / s.bpm - it) }
            println("MEASURE_BEAT ${s.id} ${s.bpm} -> ${"%.2f".format(found.bpm)} offset ${"%.0f".format(found.offsetMs)}")
            assertEquals(s.bpm * ratio, found.bpm, 0.15, s.id)
            // Phách tìm được trùng phách thật (tính cả nửa phách khi dò ra gấp đôi), trên cả bài.
            val unit = if (ratio == 2.0) s.grid.periodMs / 2 else s.grid.periodMs
            for (ms in listOf(0.0, 20_000.0, 38_000.0)) {
                val beat = found.beatFrom(ms)
                val off = beat - (beat / unit).roundToInt() * unit
                assertTrue(abs(off) < 30, "${s.id} lệch $off ms ở $beat")
            }
        }
    }

    @Test
    fun beatFinderFollowsClicksThatStartLate() {
        val rate = 22_050
        val pcm = FloatArray(rate * 30)
        val rnd = Random(4)
        val period = 60.0 / 97.3
        var t = 0.337
        while (t < 29.5) {
            val at = (t * rate).toInt()
            for (i in 0 until 600) pcm[at + i] += (rnd.nextFloat() - 0.5f) * (1 - i / 600f)
            t += period
        }
        val g = assertNotNull(BeatFinder.find(pcm, rate))
        assertEquals(97.3, g.bpm, 0.1)
        val off = (g.offsetMs - 337) / g.periodMs
        assertEquals(0.0, (off - off.roundToInt()) * g.periodMs, 15.0)
    }

    @Test
    fun beatFinderGivesUpWhenThereIsNoBeat() {
        val rate = 22_050
        val rnd = Random(8)
        assertNull(BeatFinder.find(FloatArray(rate * 30) { rnd.nextFloat() - 0.5f }, rate))
        assertNull(BeatFinder.find(FloatArray(rate * 30), rate))
        assertNull(BeatFinder.find(FloatArray(rate * 2) { rnd.nextFloat() }, rate))
        // Tiếng gõ lúc nhanh lúc chậm.
        val loose = FloatArray(rate * 30)
        var t = 0.2
        while (t < 29) {
            val at = (t * rate).toInt()
            for (i in 0 until 500) loose[at + i] = (rnd.nextFloat() - 0.5f) * (1 - i / 500f)
            t += 0.25 + rnd.nextDouble() * 0.9
        }
        assertNull(BeatFinder.find(loose, rate))
    }

    @Test
    fun gridFindsWhereToStart() {
        val g = BeatGrid(500.0, 120.0)
        assertEquals(120.0, g.beatFrom(0.0), 1e-9)
        assertEquals(620.0, g.beatFrom(121.0 + 10), 1e-9)
        // Video có 1,3 giây intro: nhạc bắt đầu sao cho ảnh đầu rơi đúng phách.
        val start = g.startFor(1000.0, 1300.0)
        assertTrue(start >= 1000.0 - 5)
        assertEquals(0.0, (start + 1300 - 120) % 500, 1e-6)
    }

    /** Ghi WAV để nghe / phân tích khi cần: -DmusicDir=... */
    @Test
    fun exportWhenAsked() {
        val dir = System.getProperty("musicDir")?.takeIf { it.isNotEmpty() } ?: return
        File(dir).mkdirs()
        for (s in Songs.all) {
            val t0 = System.nanoTime()
            val wav = s.wav(30_000)
            println("MEASURE_SONG ${s.id} ${(System.nanoTime() - t0) / 1_000_000} ms")
            File(dir, s.id + ".wav").writeBytes(wav)
        }
    }
}
