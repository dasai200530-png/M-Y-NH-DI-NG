package com.tetherlut.edit.inpaint

import com.tetherlut.edit.AtomicFiles
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.coroutines.cancellation.CancellationException

class StoredPatch(val argb: IntArray, val w: Int, val h: Int)

/**
 * Lưu mảnh vá: `patches/<photoId>/<patchId>.tlp` = "TLPT" + w,h (u32 LE) + ARGB nén Deflate
 * (mỗi điểm 4 byte A,R,G,B). Ghi nguyên tử; tệp hỏng/quá lớn → `load` trả null.
 */
class PatchStore(sessionDir: File, private val log: (String) -> Unit) {
    private val root = File(sessionDir, "patches")

    private fun dirOf(photoId: String) = File(root, photoId)
    private fun fileOf(photoId: String, patchId: String) = File(dirOf(photoId), "$patchId.tlp")

    fun save(photoId: String, patchId: String, argb: IntArray, w: Int, h: Int) {
        require(w > 0 && h > 0 && argb.size == w * h) { "bad patch size" }
        val raw = ByteArray(w * h * 4)
        for (i in argb.indices) {
            val p = argb[i]
            raw[i * 4] = (p ushr 24).toByte()
            raw[i * 4 + 1] = (p ushr 16).toByte()
            raw[i * 4 + 2] = (p ushr 8).toByte()
            raw[i * 4 + 3] = p.toByte()
        }
        val d = Deflater(Deflater.BEST_SPEED)
        val body = ByteArrayOutputStream()
        try {
            d.setInput(raw)
            d.finish()
            val buf = ByteArray(8192)
            while (!d.finished()) body.write(buf, 0, d.deflate(buf))
        } finally {
            d.end()
        }
        val header = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN)
            .put(MAGIC).putInt(w).putInt(h).array()
        AtomicFiles.write(fileOf(photoId, patchId), header + body.toByteArray())
    }

    fun load(photoId: String, patchId: String): StoredPatch? {
        val f = fileOf(photoId, patchId)
        if (!f.isFile) return null
        val inf = Inflater()
        return try {
            val bytes = f.readBytes()
            require(bytes.size > HEADER) { "patch file too short" }
            require(bytes.copyOfRange(0, 4).contentEquals(MAGIC)) { "bad patch magic" }
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val w = bb.getInt(4)
            val h = bb.getInt(8)
            require(w > 0 && h > 0 && w.toLong() * h <= MAX_PIXELS) { "bad patch size ${w}x$h" }
            val expected = w * h * 4
            val raw = ByteArray(expected)
            inf.setInput(bytes, HEADER, bytes.size - HEADER)
            var n = 0
            while (n < expected) {
                val got = inf.inflate(raw, n, expected - n)
                if (got == 0 && (inf.finished() || inf.needsInput() || inf.needsDictionary())) break
                n += got
            }
            require(n == expected) { "patch size mismatch" }
            // Dữ liệu thừa sau luồng nén = không khớp kích thước.
            require(inf.inflate(ByteArray(1)) == 0 && inf.finished()) { "patch size mismatch" }
            val px = IntArray(w * h) { i ->
                ((raw[i * 4].toInt() and 255) shl 24) or ((raw[i * 4 + 1].toInt() and 255) shl 16) or
                    ((raw[i * 4 + 2].toInt() and 255) shl 8) or (raw[i * 4 + 3].toInt() and 255)
            }
            StoredPatch(px, w, h)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            log("Không đọc được mảnh vá $photoId/$patchId: ${t.message}")
            null
        } finally {
            inf.end()
        }
    }

    /** Xóa mọi mảnh của ảnh không nằm trong [keep] (id mảnh, không kèm đuôi). */
    fun deleteUnreferenced(photoId: String, keep: Set<String>) {
        val files = dirOf(photoId).listFiles() ?: return
        for (f in files) {
            val name = f.name
            val id = if (name.endsWith(".tlp")) name.removeSuffix(".tlp") else name.substringBefore(".tlp", name)
            if (id !in keep) f.delete()
        }
    }

    private companion object {
        val MAGIC = "TLPT".toByteArray(Charsets.US_ASCII)
        const val HEADER = 12
        const val MAX_PIXELS = 16_777_216L
    }
}
