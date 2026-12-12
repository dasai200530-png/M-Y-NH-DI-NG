package com.tetherlut.app.ui.editor

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.colormatch.ColorTransfer
import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.lut.LutLibrary
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Kết quả một lần "Bắt chước màu từ ảnh mẫu". */
sealed interface ColorMatchResult {
    data class Done(val entry: LutEntry) : ColorMatchResult
    data object ReferenceUnreadable : ColorMatchResult
    data object CurrentUnreadable : ColorMatchResult
    data object LibraryFailed : ColorMatchResult
}

/** Đặt LUT [id] với cường độ 100 trong cùng một lớp chỉnh (để chỉ tốn một bước hoàn tác). */
fun EditLayer.withMatchedLut(id: String): EditLayer = withLut(LutRef.Use(id)).with(Adjust.LUT_STRENGTH, 100f)

/**
 * Điều phối "bắt chước màu": thống kê Lab của ảnh mẫu và ảnh đang sửa, nướng LUT `.cube`, nhập vào nhóm
 * [ColorTransfer.GROUP_NAME] rồi áp lên ảnh qua [apply]. Mọi phụ thuộc Android được tiêm vào nên chạy được trên JVM.
 * [decodeCurrent] giải mã ảnh gốc đang sửa (đã xoay), cạnh dài 512, ra mảng ARGB; [library] trả thư viện LUT.
 */
class ColorMatchFlow(
    private val decodeCurrent: suspend () -> IntArray,
    private val library: suspend () -> LutLibrary,
    private val apply: suspend (LutEntry) -> Unit,
    private val clock: () -> LocalDateTime = { LocalDateTime.now() },
    private val log: (String) -> Unit = {},
) {
    /** Tên mặc định "Mẫu dd/MM HH:mm" theo giờ máy. */
    fun defaultName(): String = defaultNameAt(clock())

    /** [decodeReference] giải mã ảnh mẫu (cạnh dài 512, ARGB). [name] trống → [defaultName]. Không ném lỗi (trừ hủy). */
    suspend fun run(decodeReference: suspend () -> IntArray, name: String): ColorMatchResult {
        val title = cleanName(name).ifEmpty { defaultName() }
        val reference = try {
            decodeReference()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("Bắt chước màu: không đọc được ảnh mẫu: $e")
            return ColorMatchResult.ReferenceUnreadable
        }
        val current = try {
            decodeCurrent()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("Bắt chước màu: không đọc được ảnh đang sửa: $e")
            return ColorMatchResult.CurrentUnreadable
        }
        val entry = try {
            val bytes = withContext(Dispatchers.Default) {
                val lut = ColorTransfer.bake(ColorTransfer.stats(current), ColorTransfer.stats(reference), title)
                lut.toCubeText().toByteArray(Charsets.UTF_8)
            }
            val lib = library()
            val group = lib.groupByName(ColorTransfer.GROUP_NAME) ?: lib.createGroup(ColorTransfer.GROUP_NAME)
            lib.importCube("$title.cube", bytes, group.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("Bắt chước màu: không tạo được LUT: $e")
            return ColorMatchResult.LibraryFailed
        }
        apply(entry)
        return ColorMatchResult.Done(entry)
    }

    private fun cleanName(raw: String): String = raw.filter { !it.isISOControl() }.replace('"', '\'').trim()

    companion object {
        private val NAME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM HH:mm")

        fun defaultNameAt(t: LocalDateTime): String = "Mẫu " + t.format(NAME_FORMAT)
    }
}
