package com.tetherlut.edit.beauty

import com.tetherlut.edit.AtomicFiles
import com.tetherlut.edit.EditJson
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.cancellation.CancellationException

/** Lưu kết quả phân tích: `analysis/<photoId>.json` và `analysis/<photoId>.mask`. */
class AnalysisStore(sessionDir: File, private val log: (String) -> Unit) {
    private val dir = File(sessionDir, "analysis")

    private fun jsonFile(id: String) = File(dir, "$id.json")
    private fun maskFile(id: String) = File(dir, "$id.mask")

    fun save(photoId: String, a: PhotoAnalysis, mask: CategoryMask) {
        val header = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN)
            .put(MAGIC).putInt(mask.w).putInt(mask.h).array()
        AtomicFiles.write(maskFile(photoId), header + mask.data)
        AtomicFiles.writeText(jsonFile(photoId), EditJson.encodeToString(PhotoAnalysis.serializer(), a))
    }

    fun load(photoId: String): Pair<PhotoAnalysis, CategoryMask>? {
        val jf = jsonFile(photoId)
        val mf = maskFile(photoId)
        if (!jf.isFile || !mf.isFile) return null
        return try {
            val a = EditJson.decodeFromString(PhotoAnalysis.serializer(), jf.readText(Charsets.UTF_8))
            val bytes = mf.readBytes()
            require(bytes.size >= HEADER) { "mask file too short" }
            require(bytes.copyOfRange(0, 4).contentEquals(MAGIC)) { "bad mask magic" }
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val w = bb.getInt(4)
            val h = bb.getInt(8)
            require(w > 0 && h > 0 && w.toLong() * h <= MAX_PIXELS) { "bad mask size ${w}x$h" }
            require(bytes.size.toLong() == HEADER + w.toLong() * h) { "mask size mismatch" }
            require(w == a.maskW && h == a.maskH) { "mask ${w}x$h differs from analysis ${a.maskW}x${a.maskH}" }
            a to CategoryMask(w, h, bytes.copyOfRange(HEADER, bytes.size))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            log("Không đọc được kết quả phân tích $photoId: ${t.message}")
            null
        }
    }

    fun delete(photoId: String) {
        jsonFile(photoId).delete()
        maskFile(photoId).delete()
    }

    private companion object {
        val MAGIC = "TLMK".toByteArray(Charsets.US_ASCII)
        const val HEADER = 12
        const val MAX_PIXELS = 16_777_216L
    }
}
