package com.tetherlut.app.ai

import android.graphics.Bitmap
import com.tetherlut.app.media.ImageLoader
import com.tetherlut.app.media.LumaDecoder
import com.tetherlut.edit.ai.AiConfig
import com.tetherlut.edit.ai.GeminiClient
import com.tetherlut.edit.ai.GeminiError
import com.tetherlut.edit.ai.LutChoice
import com.tetherlut.edit.ai.SuggestionOption
import com.tetherlut.edit.ai.SuggestionParser
import com.tetherlut.edit.ai.SuggestionPrompt
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lỗi AI có lời tiếng Việt cố định (cổng chặn, lỗi lạ); không bao giờ mang chi tiết ngoại lệ gốc. */
class AiFailure(messageVi: String) : Exception(messageVi)

/**
 * Hỏi Gemini gợi ý chỉnh ảnh: kiểm cổng cloud → thu nhỏ ảnh gốc → gọi → phân tích. Chạy ngoài luồng chính.
 * Không tự gọi lại khi lỗi. Hủy coroutine = hủy việc (không nuốt [CancellationException]).
 */
class SuggestionRunner(
    private val gate: CloudGate,
    private val client: GeminiClient,
    private val config: () -> AiConfig,
    private val thumb: (File) -> ByteArray,
) {
    suspend fun suggest(original: File, luts: List<LutChoice>): Result<List<SuggestionOption>> = try {
        withContext(Dispatchers.IO) {
            when (gate.check()) {
                GateResult.NoKey -> return@withContext Result.failure(AiFailure(GATE_NO_KEY))
                GateResult.Offline -> return@withContext Result.failure(AiFailure(GATE_OFFLINE))
                else -> Unit // Ok; OverLimit đã được hỏi ở giao diện trước khi tới đây
            }
            val jpeg = thumb(original)
            val json = client.generateJson(config().suggestModel, SuggestionPrompt.build(luts), jpeg)
            Result.success(SuggestionParser.parse(json, luts))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: GeminiError) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(AiFailure(GENERIC_ERROR))
    } catch (e: OutOfMemoryError) {
        Result.failure(AiFailure(GENERIC_ERROR))
    }

    companion object {
        const val GATE_NO_KEY = "Chưa nhập khóa API Gemini (Cài đặt → AI)"
        const val GATE_OFFLINE = "Không có mạng"
        const val GENERIC_ERROR = "Lỗi AI: thử lại"
        const val THUMB_EDGE = 1024
        const val THUMB_QUALITY = 85

        /** Lời báo cho người dùng từ một lỗi bất kỳ: chỉ lời tiếng Việt cố định, không bao giờ chi tiết ngoại lệ. */
        fun messageOf(e: Throwable): String = when (e) {
            is GeminiError -> e.messageVi
            is AiFailure -> e.message ?: GENERIC_ERROR
            else -> GENERIC_ERROR
        }

        /** Ảnh gốc đã xoay theo EXIF, cạnh dài đúng 1024 px (hoặc nhỏ hơn nếu ảnh nhỏ), JPEG chất lượng 85. */
        fun thumbnail(file: File): ByteArray {
            val decoded = ImageLoader.decodeSampled(file, THUMB_EDGE)
            var bmp = decoded
            try {
                val (tw, th) = LumaDecoder.targetSize(decoded.width, decoded.height, THUMB_EDGE)
                if (tw != decoded.width || th != decoded.height) {
                    bmp = Bitmap.createScaledBitmap(decoded, tw, th, true)
                }
                val out = ByteArrayOutputStream()
                if (!bmp.compress(Bitmap.CompressFormat.JPEG, THUMB_QUALITY, out)) error("jpeg")
                return out.toByteArray()
            } finally {
                if (bmp !== decoded) bmp.recycle()
                decoded.recycle()
            }
        }
    }
}
