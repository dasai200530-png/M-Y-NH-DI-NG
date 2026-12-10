package com.tetherlut.edit.lut

class LutFormatException(val messageVi: String) : Exception(messageVi)

/** LUT 3D. [data] có size³×3 phần tử, thứ tự R nhanh nhất, rồi G, rồi B. */
class CubeLut(
    val size: Int,
    val data: FloatArray,
    val domainMin: FloatArray,
    val domainMax: FloatArray,
    val title: String?,
) {
    /** Lấy mẫu trilinear: chuẩn hóa theo domain, kẹp 0..1, nội suy trong lưới N³. */
    fun sample(r: Float, g: Float, b: Float, out: FloatArray) {
        val max = (size - 1).toFloat()
        val fr = norm(r, 0) * max
        val fg = norm(g, 1) * max
        val fb = norm(b, 2) * max
        val r0 = minOf(fr.toInt(), size - 2)
        val g0 = minOf(fg.toInt(), size - 2)
        val b0 = minOf(fb.toInt(), size - 2)
        val tr = fr - r0
        val tg = fg - g0
        val tb = fb - b0
        for (ch in 0 until 3) {
            val c00 = lerp(at(r0, g0, b0, ch), at(r0 + 1, g0, b0, ch), tr)
            val c10 = lerp(at(r0, g0 + 1, b0, ch), at(r0 + 1, g0 + 1, b0, ch), tr)
            val c01 = lerp(at(r0, g0, b0 + 1, ch), at(r0 + 1, g0, b0 + 1, ch), tr)
            val c11 = lerp(at(r0, g0 + 1, b0 + 1, ch), at(r0 + 1, g0 + 1, b0 + 1, ch), tr)
            out[ch] = lerp(lerp(c00, c10, tg), lerp(c01, c11, tg), tb)
        }
    }

    private fun norm(c: Float, ch: Int): Float {
        val u = (c - domainMin[ch]) / (domainMax[ch] - domainMin[ch])
        return if (u < 0f) 0f else if (u > 1f) 1f else u
    }

    private fun at(r: Int, g: Int, b: Int, ch: Int): Float = data[((b * size + g) * size + r) * 3 + ch]

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    fun toCubeText(): String {
        val sb = StringBuilder()
        if (title != null) sb.append("TITLE \"").append(title).append("\"\n")
        sb.append("LUT_3D_SIZE ").append(size).append('\n')
        sb.append("DOMAIN_MIN ").append(domainMin.joinToString(" ")).append('\n')
        sb.append("DOMAIN_MAX ").append(domainMax.joinToString(" ")).append('\n')
        for (i in 0 until size * size * size) {
            sb.append(data[i * 3]).append(' ').append(data[i * 3 + 1]).append(' ').append(data[i * 3 + 2]).append('\n')
        }
        return sb.toString()
    }
}

object CubeParser {
    private const val MIN_SIZE = 2
    private const val MAX_SIZE = 65
    private val WHITESPACE = Regex("\\s+")

    fun parse(text: String): CubeLut {
        var size = 0
        var title: String? = null
        val dMin = floatArrayOf(0f, 0f, 0f)
        val dMax = floatArrayOf(1f, 1f, 1f)
        var data: FloatArray? = null
        var count = 0

        text.removePrefix("\uFEFF").lines().forEachIndexed { index, raw ->
            val lineNo = index + 1
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            val parts = line.split(WHITESPACE)
            when (parts[0]) {
                "TITLE" -> title = line.removePrefix("TITLE").trim().removeSurrounding("\"")
                "LUT_1D_SIZE" -> throw LutFormatException("Không hỗ trợ LUT 1D (dòng $lineNo).")
                "LUT_3D_SIZE" -> {
                    val n = parts.getOrNull(1)?.toIntOrNull()
                        ?: throw LutFormatException("Kích thước LUT không hợp lệ ở dòng $lineNo.")
                    if (n !in MIN_SIZE..MAX_SIZE) {
                        throw LutFormatException("Kích thước LUT phải từ $MIN_SIZE đến $MAX_SIZE (dòng $lineNo).")
                    }
                    if (data != null) throw LutFormatException("LUT_3D_SIZE xuất hiện hai lần (dòng $lineNo).")
                    size = n
                    data = FloatArray(n * n * n * 3)
                }
                "DOMAIN_MIN" -> readTriple(parts, lineNo, dMin)
                "DOMAIN_MAX" -> readTriple(parts, lineNo, dMax)
                "LUT_3D_INPUT_RANGE" -> {
                    val a = parts.getOrNull(1)?.toFloatOrNull()
                    val b = parts.getOrNull(2)?.toFloatOrNull()
                    if (a == null || b == null || !a.isFinite() || !b.isFinite()) {
                        throw LutFormatException("Dòng $lineNo: LUT_3D_INPUT_RANGE cần hai số hợp lệ.")
                    }
                    dMin.fill(a)
                    dMax.fill(b)
                }
                else -> {
                    if (parts[0][0].isLetter()) return@forEachIndexed
                    val d = data ?: throw LutFormatException("Thiếu dòng LUT_3D_SIZE trước dữ liệu (dòng $lineNo).")
                    if (count * 3 >= d.size) throw LutFormatException("Thừa dữ liệu ở dòng $lineNo.")
                    if (parts.size != 3) throw LutFormatException("Dòng $lineNo phải có đúng 3 số.")
                    val v = FloatArray(3)
                    readTriple(parts, lineNo, v, offset = 0)
                    v.copyInto(d, count * 3)
                    count++
                }
            }
        }

        val d = data ?: throw LutFormatException("Không tìm thấy LUT_3D_SIZE trong tệp.")
        if (count < size * size * size) {
            throw LutFormatException("Tệp LUT bị thiếu dữ liệu: cần ${size * size * size} dòng, chỉ có $count.")
        }
        for (ch in 0 until 3) {
            if (dMax[ch] <= dMin[ch]) throw LutFormatException("Miền giá trị (DOMAIN) không hợp lệ.")
        }
        return CubeLut(size, d, dMin, dMax, title)
    }

    /** Đọc 3 số; với DOMAIN_* bỏ qua từ khóa đầu (offset = 1), với dòng dữ liệu offset = 0. */
    private fun readTriple(parts: List<String>, lineNo: Int, into: FloatArray, offset: Int = 1) {
        if (parts.size < offset + 3) throw LutFormatException("Dòng $lineNo thiếu giá trị.")
        for (i in 0 until 3) {
            val f = parts[offset + i].toFloatOrNull()
            if (f == null || !f.isFinite()) {
                throw LutFormatException("Không đọc được số \"${parts[offset + i]}\" ở dòng $lineNo.")
            }
            into[i] = f
        }
    }
}
