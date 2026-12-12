package com.tetherlut.app.logo

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.tetherlut.edit.AtomicFiles
import com.tetherlut.edit.store.SettingsStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Logo / chữ ký của người dùng: một tệp `logo/logo.png` trong bộ nhớ trong của app (cạnh dài ≤ 2048), mã băm nội dung
 * (16 ký tự đầu SHA-256) ghi vào `Settings.logo.fileHash` để đưa vào khóa render. Không bao giờ sửa ảnh gốc.
 */
class LogoStore(
    filesDir: File,
    private val settings: SettingsStore,
    private val log: (String) -> Unit,
    private val resolver: ContentResolver,
) {
    private val file = File(filesDir, "logo/logo.png")
    private val lock = Any()
    private var cached: Pair<String, Bitmap>? = null

    /** Giải mã ảnh ở [uri], thu về cạnh dài ≤ 2048, ghi PNG nguyên tử và cập nhật `fileHash`. Lỗi → ném, không đổi gì. */
    suspend fun import(uri: Uri) = withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            ?: throw IllegalStateException("Không mở được ảnh logo")
        check(bounds.outWidth > 0 && bounds.outHeight > 0) { "Không đọc được ảnh logo" }
        val longEdge = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (longEdge / (sample * 2) >= MAX_EDGE) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IllegalStateException("Không giải mã được ảnh logo")
        val scaled = fit(decoded)
        val bytes = try {
            ByteArrayOutputStream().also { check(scaled.compress(Bitmap.CompressFormat.PNG, 100, it)) { "Nén PNG thất bại" } }
                .toByteArray()
        } finally {
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
        }
        val hash = hashOf(bytes)
        synchronized(lock) {
            AtomicFiles.write(file, bytes)
            cached = null
        }
        settings.update { it.copy(logo = it.logo.copy(fileHash = hash)) }
        log("Logo: đã nhập ${bytes.size} byte, hash=$hash")
    }

    /** Logo hiện tại (giữ trong bộ nhớ theo `fileHash`); null khi chưa có hoặc tệp hỏng. */
    fun load(): Bitmap? {
        val hash = settings.get().logo.fileHash ?: return null
        synchronized(lock) {
            cached?.takeIf { it.first == hash && !it.second.isRecycled }?.let { return it.second }
            if (!file.exists()) return null
            val bmp = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()
            if (bmp == null) {
                log("Logo: không đọc được ${file.path}")
                return null
            }
            cached = hash to bmp
            return bmp
        }
    }

    fun remove() {
        synchronized(lock) {
            cached = null
            file.delete()
        }
        settings.update { it.copy(logo = it.logo.copy(fileHash = null)) }
        log("Logo: đã xóa")
    }

    private fun fit(src: Bitmap): Bitmap {
        val longEdge = maxOf(src.width, src.height)
        if (longEdge <= MAX_EDGE) return src
        val k = MAX_EDGE.toDouble() / longEdge
        return Bitmap.createScaledBitmap(
            src,
            (src.width * k).roundToInt().coerceAtLeast(1),
            (src.height * k).roundToInt().coerceAtLeast(1),
            true,
        )
    }

    private fun hashOf(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }.take(16)

    private companion object {
        const val MAX_EDGE = 2048
    }
}
