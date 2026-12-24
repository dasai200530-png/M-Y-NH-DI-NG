package com.tetherlut.edit.music

import com.tetherlut.edit.video.WavWriter

/**
 * Một bài nhạc do app tự tạo bằng tổng hợp âm thanh: không dùng bản ghi hay giai điệu của ai nên không vướng bản quyền,
 * không làm nặng APK, và biết chính xác từng phách.
 */
class Song internal constructor(
    val id: String,
    val nameVi: String,
    val moodVi: String,
    val bpm: Int,
    private val swing: Double = 0.0,
    private val score: Stage.() -> Unit,
) {
    val grid: BeatGrid = BeatGrid(60_000.0 / bpm)

    /** Lưới theo ô nhịp (4 phách), để nhạc vào đúng đầu ô khi video có intro. */
    val barGrid: BeatGrid = BeatGrid(240_000.0 / bpm)

    /** PCM 16 bit hai kênh, [Songs.RATE] Hz, dài [ms]. */
    fun render(ms: Int): ShortArray {
        require(ms in 1..MAX_MS)
        return Stage((ms.toLong() * Songs.RATE / 1000).toInt(), bpm, swing).apply(score).master()
    }

    fun wav(ms: Int): ByteArray = WavWriter.pcm16(Songs.RATE, 2, render(ms))

    private companion object {
        const val MAX_MS = 180_000
    }
}

object Songs {
    const val RATE = Voices.RATE

    fun byId(id: String?): Song? = all.firstOrNull { it.id == id }

    /** Một nốt của giai điệu: phách trong ô nhịp, cao độ MIDI, số phách ngân. */
    private class Note(val beat: Double, val midi: Int, val beats: Double)

    /** Viết giai điệu một ô nhịp: từng cặp (cao độ, số phách) nối nhau từ phách [from]; cao độ 0 = lặng. */
    private fun line(from: Double, vararg notes: Pair<Int, Double>): List<Note> {
        var t = from
        return notes.mapNotNull { (m, d) -> (if (m == 0) null else Note(t, m, d)).also { t += d } }
    }

    private val nangSom = Song("nang-som", "Nắng sớm", "Êm, piano", 72) {
        // C G/B Am F
        val chords = listOf(
            intArrayOf(60, 64, 67, 72), intArrayOf(59, 62, 67, 71), intArrayOf(57, 60, 64, 69), intArrayOf(57, 60, 65, 69),
        )
        val roots = intArrayOf(48, 47, 45, 41)
        val tune = listOf(
            line(0.0, 76 to 1.5, 74 to 0.5, 72 to 2.0),
            line(0.0, 74 to 1.0, 71 to 1.0, 67 to 2.0),
            line(0.5, 72 to 0.5, 76 to 1.0, 81 to 1.5, 79 to 0.5),
            line(0.0, 77 to 1.5, 76 to 0.5, 72 to 2.0),
        )
        for (b in 0 until bars) {
            val c = chords[b % 4]
            val root = roots[b % 4]
            for ((k, i) in intArrayOf(0, 1, 2, 3, 2, 1, 2, 1).withIndex()) {
                piano(b, k * 0.5, c[i], 1.5, if (k == 0) 0.42 else 0.3, pan = -0.2 + 0.1 * i)
            }
            piano(b, 0.0, root, 4.0, 0.45)
            if (b >= 1) for ((k, m) in c.withIndex()) strings(b, 0.0, m, 4.0, 0.13, pan = -0.45 + 0.3 * k, attack = 0.6)
            if (b >= 2) for (t in tune[b % 4]) piano(b, t.beat, t.midi, t.beats, 0.5, pan = 0.1, wet = 0.4)
            if (b >= 4) {
                bass(b, 0.0, root, 2.0, 0.3)
                bass(b, 2.0, root, 2.0, 0.24)
                kick(b, 0.0, 0.3)
                kick(b, 2.0, 0.24)
                for (k in 0..7) shaker(b, k * 0.5, if (k % 2 == 0) 0.05 else 0.09)
            }
        }
    }

    private val chuyenDi = Song("chuyen-di", "Chuyến đi", "Vui, ukulele", 112) {
        // G D Em C
        val chords = listOf(
            intArrayOf(62, 67, 71, 74), intArrayOf(62, 66, 69, 74), intArrayOf(64, 67, 71, 76), intArrayOf(60, 64, 67, 76),
        )
        val roots = intArrayOf(43, 38, 40, 36)
        val tune = listOf(
            line(0.0, 79 to 0.5, 81 to 0.5, 83 to 1.5, 79 to 0.5, 81 to 1.0),
            line(0.0, 78 to 1.5, 76 to 0.5, 74 to 2.0),
            line(0.0, 76 to 0.5, 79 to 0.5, 83 to 1.0, 81 to 0.5, 79 to 1.5),
            line(0.0, 76 to 1.0, 79 to 1.0, 74 to 2.0),
        )
        for (b in 0 until bars) {
            val c = chords[b % 4]
            val root = roots[b % 4]
            for (beat in doubleArrayOf(0.0, 1.0, 1.5, 2.5, 3.0, 3.5)) {
                val up = beat % 1.0 != 0.0
                for (k in 0..3) {
                    guitar(b, beat, c[if (up) 3 - k else k], 0.9, if (up) 0.2 else 0.3, pan = -0.35, late = k * 0.012)
                }
            }
            for (k in 0..7) shaker(b, k * 0.5, if (k % 2 == 0) 0.1 else 0.16)
            if (b >= 1) {
                clap(b, 1.0, 0.4)
                clap(b, 3.0, 0.4)
            }
            if (b >= 2) {
                kick(b, 0.0, 0.6)
                kick(b, 2.0, 0.55)
                kick(b, 2.5, 0.35)
                bass(b, 0.0, root, 1.4, 0.42)
                bass(b, 2.0, root, 0.9, 0.38)
                bass(b, 3.0, root + 7, 0.9, 0.32)
            }
            if (b >= 4) for (t in tune[b % 4]) flute(b, t.beat, t.midi, t.beats, 0.3)
            if (b % 8 == 4) cymbal(b, 0.0, 0.16)
        }
    }

    private val thanhXuan = Song("thanh-xuan", "Thanh xuân", "Ấm, có trống", 92) {
        // F G Em Am | F G C C
        val chords = listOf(
            intArrayOf(60, 65, 69), intArrayOf(62, 67, 71), intArrayOf(59, 64, 67), intArrayOf(60, 64, 69),
            intArrayOf(60, 65, 69), intArrayOf(62, 67, 71), intArrayOf(60, 64, 67), intArrayOf(60, 64, 67),
        )
        val roots = intArrayOf(41, 43, 40, 45, 41, 43, 48, 48)
        val tune = listOf(
            line(0.0, 72 to 1.0, 76 to 0.5, 77 to 1.5, 76 to 1.0),
            line(0.0, 74 to 1.5, 71 to 0.5, 74 to 2.0),
            line(0.0, 71 to 1.0, 74 to 0.5, 76 to 1.5, 74 to 1.0),
            line(0.0, 72 to 3.0),
            line(0.0, 72 to 1.0, 77 to 1.0, 79 to 1.0, 81 to 1.0),
            line(0.0, 79 to 1.5, 77 to 0.5, 74 to 2.0),
            line(0.0, 76 to 2.0, 74 to 1.0, 72 to 1.0),
            line(0.0, 72 to 3.0),
        )
        for (b in 0 until bars) {
            val i = b % 8
            val c = chords[i]
            for (k in 0..7) {
                if (k % 2 == 0) for (m in c) piano(b, k * 0.5, m, 0.6, 0.26, pan = -0.15)
                guitar(b, k * 0.5, c[intArrayOf(0, 1, 2, 1, 0, 2, 1, 2)[k]] + 12, 1.0, 0.2, pan = 0.4)
            }
            piano(b, 0.0, roots[i], 4.0, 0.34)
            if (b >= 2) {
                kick(b, 0.0, 0.62)
                kick(b, 1.5, 0.35)
                kick(b, 2.0, 0.5)
                snare(b, 1.0, 0.36)
                snare(b, 3.0, 0.4)
                for (k in 0..7) hat(b, k * 0.5, if (k % 2 == 0) 0.16 else 0.1)
                bass(b, 0.0, roots[i], 1.4, 0.42)
                bass(b, 1.5, roots[i], 0.5, 0.32)
                bass(b, 2.0, roots[i], 1.9, 0.4)
                for (t in tune[i]) piano(b, t.beat, t.midi, t.beats, 0.48, pan = 0.1, wet = 0.4)
            }
            if (b >= 4) for ((k, m) in c.withIndex()) strings(b, 0.0, m + 12, 4.0, 0.12, pan = -0.4 + 0.4 * k)
            if (b % 4 == 2) cymbal(b, 0.0, 0.18)
        }
    }

    private val phoDem = Song("pho-dem", "Phố đêm", "Lo-fi, chậm", 78, swing = 0.12) {
        // Dm7 G7 Cmaj7 A7
        val chords = listOf(
            intArrayOf(53, 57, 60, 64), intArrayOf(53, 55, 59, 65), intArrayOf(52, 55, 59, 64), intArrayOf(52, 55, 61, 64),
        )
        val roots = intArrayOf(38, 43, 36, 45)
        val tune = listOf(
            line(0.5, 77 to 0.5, 76 to 0.5, 72 to 1.5, 74 to 1.0),
            line(0.0, 71 to 1.5, 0 to 1.0, 74 to 0.5, 77 to 1.0),
            line(0.0, 76 to 1.5, 74 to 0.5, 71 to 1.0, 67 to 1.0),
            line(0.0, 69 to 2.0, 0 to 0.5, 73 to 0.5, 76 to 1.0),
        )
        for (b in 0 until bars) {
            val c = chords[b % 4]
            val root = roots[b % 4]
            put("crackle", b, 0.0, 0.16, wet = 0.0) { Voices.crackle(4 * beatSec) }
            for ((k, m) in c.withIndex()) {
                ep(b, 0.0, m, 2.3, 0.26, pan = -0.3 + 0.2 * k)
                ep(b, 2.5, m, 1.4, 0.2, pan = -0.3 + 0.2 * k)
            }
            if (b >= 1) {
                kick(b, 0.0, 0.75)
                kick(b, 2.0, 0.6)
                kick(b, 2.5, 0.35)
                snare(b, 1.0, 0.42)
                snare(b, 3.0, 0.45)
                for (k in 0..7) hat(b, k * 0.5, if (k % 2 == 0) 0.15 else 0.09)
                bass(b, 0.0, root, 1.8, 0.5)
                bass(b, 2.0, root, 0.9, 0.44)
                bass(b, 3.0, root + 7, 0.9, 0.34)
            }
            if (b >= 2 && b % 8 < 6) for (t in tune[b % 4]) ep(b, t.beat, t.midi, t.beats, 0.3, pan = 0.25)
        }
    }

    private val batNhip = Song("bat-nhip", "Bật nhịp", "Nhanh, điện tử", 126) {
        // Am F C G
        val chords = listOf(
            intArrayOf(57, 60, 64, 69), intArrayOf(57, 60, 65, 69), intArrayOf(55, 60, 64, 67), intArrayOf(55, 59, 62, 67),
        )
        val roots = intArrayOf(45, 41, 48, 43)
        val riff = intArrayOf(3, -1, 2, 3, -1, 1, 2, -1, 3, -1, 2, 1, -1, 2, 3, -1)
        for (b in 0 until bars) {
            val c = chords[b % 4]
            for ((k, i) in riff.withIndex()) if (i >= 0) synth(b, k * 0.25, c[i] + 12, 0.3, 0.34, pan = if (k % 2 == 0) -0.3 else 0.3)
            for (k in 0..3) kick(b, k.toDouble(), if (b == 0) 0.7 else 0.95, hard = true)
            if (b >= 1) {
                clap(b, 1.0, 0.45)
                clap(b, 3.0, 0.45)
            }
            if (b == 1 || b % 8 == 7) put("riser", b, 0.0, 0.35, wet = 0.2) { Voices.riser(4 * beatSec) }
            if (b >= 2 && b % 16 != 15) {
                for (k in 0..3) {
                    hat(b, k + 0.5, 0.26, open = true)
                    bass(b, k + 0.5, roots[b % 4], 0.42, 0.55, pump = true)
                }
                for (k in 0..15) hat(b, k * 0.25, 0.09, pan = -0.3)
                for ((k, m) in c.withIndex()) strings(b, 0.0, m + 12, 4.0, 0.2, pan = -0.6 + 0.4 * k, pump = true, attack = 0.02)
            }
            if (b % 8 == 2) cymbal(b, 0.0, 0.3)
        }
    }

    private val manBac = Song("man-bac", "Màn bạc", "Hoành tráng", 80) {
        // Dm Bb F C
        val chords = listOf(
            intArrayOf(62, 65, 69), intArrayOf(62, 65, 70), intArrayOf(60, 65, 69), intArrayOf(60, 64, 67),
        )
        val roots = intArrayOf(38, 34, 41, 36)
        val tune = listOf(
            line(0.0, 74 to 3.0, 77 to 1.0),
            line(0.0, 77 to 2.0, 74 to 2.0),
            line(0.0, 72 to 3.0, 69 to 1.0),
            line(0.0, 72 to 2.0, 76 to 2.0),
        )
        for (b in 0 until bars) {
            val c = chords[b % 4]
            val root = roots[b % 4]
            // Dày dần trong mấy ô nhịp đầu.
            val build = (0.5 + b * 0.1).coerceAtMost(1.0)
            for (k in 0..7) piano(b, k * 0.5, c[intArrayOf(0, 2, 1, 2, 0, 2, 1, 2)[k]] + 12, 0.8, 0.24 * build, pan = 0.25, wet = 0.45)
            for ((k, m) in c.withIndex()) strings(b, 0.0, m, 4.0, 0.3 * build, pan = -0.5 + 0.5 * k, attack = 0.25)
            strings(b, 0.0, root + 12, 4.0, 0.32 * build, attack = 0.15)
            bass(b, 0.0, root, 4.0, 0.4 * build)
            drum(b, 0.0, 33, 0.95 * build)
            if (b >= 2) {
                drum(b, 1.5, 38, 0.45, pan = -0.4)
                drum(b, 2.0, 33, 0.7)
                drum(b, 3.0, 38, 0.5, pan = 0.4)
                drum(b, 3.5, 41, 0.45, pan = 0.4)
                for (t in tune[b % 4]) strings(b, t.beat, t.midi, t.beats, 0.36, pan = 0.1, attack = 0.12)
            }
            if (b % 4 == 2) cymbal(b, 0.0, 0.3)
        }
    }

    private val tetVe = Song("tet-ve", "Tết về", "Rộn ràng, đàn tranh", 108) {
        // Ngũ cung Rê: D E F# A B
        val harmony = listOf(intArrayOf(62, 66, 69), intArrayOf(59, 62, 66), intArrayOf(59, 62, 67), intArrayOf(61, 64, 69))
        val roots = intArrayOf(38, 47, 43, 45)
        val tune = listOf(
            line(0.0, 74 to 0.5, 76 to 0.5, 78 to 1.0, 81 to 0.5, 78 to 0.5, 76 to 1.0),
            line(0.0, 74 to 0.5, 71 to 0.5, 74 to 1.0, 78 to 0.5, 76 to 0.5, 74 to 1.0),
            line(0.0, 71 to 0.5, 74 to 0.5, 76 to 0.5, 78 to 0.5, 83 to 1.0, 81 to 1.0),
            line(0.0, 81 to 0.5, 78 to 0.5, 76 to 1.0, 74 to 0.5, 76 to 0.5, 69 to 1.0),
        )
        val run = intArrayOf(62, 64, 66, 69, 71, 74, 76, 78, 81, 83)
        for (b in 0 until bars) {
            val i = b % 4
            // Đầu mỗi bốn ô: lướt dây đàn tranh.
            if (i == 0) for ((k, m) in run.withIndex()) zither(b, 0.0, m, 1.2, 0.16, pan = -0.5 + 0.1 * k, late = k * 0.028)
            for (t in tune[i]) zither(b, t.beat, t.midi, t.beats + 0.5, 0.42, pan = -0.15)
            for (k in 0..3) for ((j, m) in harmony[i].withIndex()) guitar(b, k + 0.5, m, 0.5, 0.17, pan = 0.35, late = j * 0.008)
            drum(b, 0.0, 41, 0.75)
            drum(b, 1.5, 45, 0.4, pan = -0.3)
            drum(b, 2.0, 41, 0.62)
            drum(b, 3.0, 45, 0.45, pan = 0.3)
            drum(b, 3.5, 45, 0.4, pan = 0.3)
            for (k in 0..3) hat(b, k + 0.5, 0.2, open = true)
            if (b >= 2) {
                bass(b, 0.0, roots[i], 1.5, 0.42)
                bass(b, 2.0, roots[i], 1.5, 0.38)
                clap(b, 1.0, 0.28)
                clap(b, 3.0, 0.28)
            }
            if (b >= 4) for (t in tune[i]) if (t.beats >= 1.0) flute(b, t.beat, t.midi, t.beats, 0.24, pan = 0.3)
            if (i == 0) cymbal(b, 0.0, 0.3)
        }
    }

    private val giangSinh = Song("giang-sinh", "Đêm tuyết", "Ấm áp, chuông", 100) {
        // C Am Dm G | C Am F G
        val chords = listOf(
            intArrayOf(60, 64, 67), intArrayOf(60, 64, 69), intArrayOf(62, 65, 69), intArrayOf(59, 62, 67),
            intArrayOf(60, 64, 67), intArrayOf(60, 64, 69), intArrayOf(60, 65, 69), intArrayOf(59, 62, 67),
        )
        val roots = intArrayOf(36, 45, 38, 43, 36, 45, 41, 43)
        val tune = listOf(
            line(0.0, 84 to 1.0, 79 to 0.5, 81 to 0.5, 79 to 1.0, 76 to 1.0),
            line(0.0, 81 to 1.5, 79 to 0.5, 76 to 2.0),
            line(0.0, 77 to 1.0, 81 to 1.0, 86 to 1.0, 84 to 1.0),
            line(0.0, 83 to 2.0, 79 to 2.0),
            line(0.0, 84 to 1.0, 88 to 1.0, 86 to 0.5, 84 to 0.5, 79 to 1.0),
            line(0.0, 81 to 1.0, 84 to 1.0, 81 to 2.0),
            line(0.0, 77 to 1.0, 81 to 0.5, 84 to 0.5, 81 to 1.0, 77 to 1.0),
            line(0.0, 79 to 1.0, 83 to 1.0, 86 to 2.0),
        )
        for (b in 0 until bars) {
            val i = b % 8
            val c = chords[i]
            for (k in 0..7) put("sl", b, k * 0.5, if (k % 2 == 0) 0.3 else 0.18, pan = 0.35) { Voices.sleigh() }
            for (t in tune[i]) bell(b, t.beat, t.midi, t.beats, 0.4)
            for (k in 0..3) for (m in c) piano(b, k + (if (k % 2 == 0) 0.0 else 0.5), m, 0.8, 0.2, pan = -0.25)
            if (b >= 1) for ((k, m) in c.withIndex()) strings(b, 0.0, m, 4.0, 0.16, pan = -0.4 + 0.4 * k)
            bass(b, 0.0, roots[i], 1.9, 0.4)
            bass(b, 2.0, roots[i] + 7, 1.9, 0.32)
            if (b >= 2) {
                kick(b, 0.0, 0.5)
                kick(b, 2.0, 0.45)
                snare(b, 1.0, 0.16)
                snare(b, 3.0, 0.18)
            }
        }
    }

    val all: List<Song> = listOf(nangSom, thanhXuan, phoDem, chuyenDi, batNhip, manBac, tetVe, giangSinh)
}
