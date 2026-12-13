package com.tetherlut.edit.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.common.CharacterSetECI
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Ma trận QR đen/trắng, [size] x [size] ô (kể cả viền trắng).
 * `true` = ô đen. Chỉ đọc; không phụ thuộc kiểu vẽ.
 */
class QrMatrix(val size: Int, private val bits: BooleanArray) {

    init {
        require(size >= 0) { "size phải không âm" }
        require(bits.size == size * size) { "bits phải có size*size phần tử" }
    }

    operator fun get(x: Int, y: Int): Boolean {
        if (x !in 0 until size || y !in 0 until size) {
            throw IndexOutOfBoundsException("ô ($x,$y) nằm ngoài ma trận $size x $size")
        }
        return bits[y * size + x]
    }
}

/** Mã hóa chuỗi thành QR (mức sửa lỗi M, UTF-8). */
object QrEncoder {

    fun encode(text: String, quietZone: Int = 4): QrMatrix {
        require(text.isNotEmpty()) { "Nội dung QR không được rỗng" }
        require(quietZone >= 0) { "quietZone phải không âm" }

        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to CharacterSetECI.UTF8.name,
            EncodeHintType.MARGIN to quietZone,
        )
        val matrix = try {
            QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        } catch (e: WriterException) {
            throw IllegalArgumentException("Nội dung quá dài để tạo QR", e)
        }

        val size = matrix.width
        val bits = BooleanArray(size * size)
        for (y in 0 until size) for (x in 0 until size) {
            bits[y * size + x] = matrix.get(x, y)
        }
        return QrMatrix(size, bits)
    }
}
