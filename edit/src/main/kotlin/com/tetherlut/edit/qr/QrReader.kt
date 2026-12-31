package com.tetherlut.edit.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/** Đọc mã QR trong một khung hình camera. */
object QrReader {
    private val hints = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
    )

    /**
     * Nội dung QR, hoặc null khi khung hình không có mã đọc được. Khoảng 0,6% mã ghép có hoa văn giống ô góc làm ZXing bắt
     * nhầm góc dù hình rất rõ; đọc lại trên hình xoay 90° thì được.
     */
    fun decode(argb: IntArray, width: Int, height: Int): String? =
        read(argb, width, height) ?: read(IntArray(width * height) { argb[it % height * width + width - 1 - it / height] }, height, width)

    private fun read(argb: IntArray, width: Int, height: Int): String? {
        val source = RGBLuminanceSource(width, height, argb)
        return try {
            QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), hints).text
        } catch (e: NotFoundException) {
            null
        } catch (e: ReaderException) {
            null
        }
    }
}
