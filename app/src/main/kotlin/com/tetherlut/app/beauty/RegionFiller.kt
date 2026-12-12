package com.tetherlut.app.beauty

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.tetherlut.edit.ai.AiConfig
import com.tetherlut.edit.ai.GeminiClient
import com.tetherlut.edit.ai.GeminiError
import com.tetherlut.edit.ai.GenerativeMode
import com.tetherlut.edit.inpaint.ImageResize
import com.tetherlut.edit.inpaint.InpaintRegion
import com.tetherlut.edit.inpaint.PatchMatch
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

/** Ảnh đã giải mã: điểm ảnh ARGB và kích thước. */
class DecodedImage(val pixels: IntArray, val width: Int, val height: Int)

/**
 * Điền vùng [mask] (byte khác 0 = cần điền) của ảnh ARGB [w]×[h]. Trả ảnh [w]×[h] đã điền, hoặc null khi không có
 * vùng nguồn. Hủy bằng hủy coroutine. [maxWorkSide] là cạnh dài tối đa của vùng làm việc mà bộ điền nhận.
 */
interface RegionFiller {
    val maxWorkSide: Int get() = InpaintRegion.MAX_WORK_SIDE

    suspend fun fill(pixels: IntArray, w: Int, h: Int, mask: ByteArray): IntArray?
}

/** "Xóa vật thể" như cũ: PatchMatch trên máy, vùng làm việc ≤ 2048. */
class PatchMatchFiller(private val progress: (Float) -> Unit = {}) : RegionFiller {
    override val maxWorkSide: Int = InpaintRegion.MAX_WORK_SIDE

    override suspend fun fill(pixels: IntArray, w: Int, h: Int, mask: ByteArray): IntArray? {
        val ctx = currentCoroutineContext()
        return PatchMatch.inpaint(pixels, w, h, mask, isCancelled = { !ctx.isActive }, progress = progress)
    }
}

/**
 * Gửi vùng cắt (≤ [maxWorkSide] = 1536) và mặt nạ trắng/đen cho Gemini, nhận ảnh sửa. Kết quả khác kích thước thì co
 * giãn song tuyến về w×h. Giải mã hỏng → [GeminiError.BadResponse]. Bộ mã hóa/giải mã được tiêm để thử trên JVM.
 * Không ghi log byte ảnh hay nội dung yêu cầu.
 */
class GeminiFiller(
    private val client: GeminiClient,
    private val config: AiConfig,
    private val mode: GenerativeMode,
    private val encodePng: (IntArray, Int, Int) -> ByteArray,
    private val encodeMaskPng: (ByteArray, Int, Int) -> ByteArray,
    private val decode: (ByteArray) -> DecodedImage?,
) : RegionFiller {
    override val maxWorkSide: Int = MAX_SIDE

    override suspend fun fill(pixels: IntArray, w: Int, h: Int, mask: ByteArray): IntArray? {
        val strict = ByteArray(mask.size) { if (mask[it].toInt() != 0) -1 else 0 } // đúng 0/255, trắng = sửa
        val image = encodePng(pixels, w, h)
        val maskPng = encodeMaskPng(strict, w, h)
        val bytes = client.editImage(config.imageModel, mode.prompt, image, "image/png", maskPng)
        val img = decode(bytes) ?: throw GeminiError.BadResponse("undecodable image")
        if (img.width <= 0 || img.height <= 0 || img.pixels.size < img.width * img.height) throw GeminiError.BadResponse("bad image size")
        return if (img.width == w && img.height == h) img.pixels else ImageResize.bilinear(img.pixels, img.width, img.height, w, h)
    }

    companion object {
        const val MAX_SIDE = 1536
    }
}

/** Bộ mã hóa/giải mã mặc định trên Android (không dùng trong kiểm thử JVM). */
object AndroidImageCodecs {
    fun encodePng(pixels: IntArray, w: Int, h: Int): ByteArray {
        val bmp = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        try {
            return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        } finally {
            bmp.recycle()
        }
    }

    /** [mask] đúng 0/255 → PNG xám-trắng-đen đục (trắng = vùng sửa). */
    fun encodeMaskPng(mask: ByteArray, w: Int, h: Int): ByteArray =
        encodePng(IntArray(w * h) { if (mask[it].toInt() != 0) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }, w, h)

    fun decode(bytes: ByteArray): DecodedImage? {
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        try {
            val px = IntArray(bmp.width * bmp.height)
            bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            for (i in px.indices) px[i] = px[i] or (0xFF shl 24) // kết quả luôn đục
            return DecodedImage(px, bmp.width, bmp.height)
        } finally {
            bmp.recycle()
        }
    }
}
