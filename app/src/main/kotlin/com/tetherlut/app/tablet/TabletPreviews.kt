package com.tetherlut.app.tablet

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.tetherlut.app.media.ImageLoader
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.tablet.PreviewSize
import com.tetherlut.edit.tablet.PreviewSizing
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore

/**
 * Bản xem trước (2048 px và 512 px, JPEG 85) dựng từ JPEG **đã Lưu** trong MediaStore, cache ở `dir/<buổi>/`.
 * Chỉ mở `saved.uri` để đọc; không bao giờ phục vụ ảnh gốc hay file đủ phân giải. Mọi lỗi → `null`, log một lần mỗi khóa.
 * [file] chặn (gọi trên luồng máy chủ); [warm] và [retainOnly] chạy trên một luồng nền riêng.
 */
class TabletPreviews(
    private val resolver: ContentResolver,
    private val dir: File,
    private val log: (String) -> Unit,
    now: () -> Long = System::currentTimeMillis,
) {
    private val gate = Semaphore(MAX_PARALLEL)
    private val locks = ConcurrentHashMap<String, Any>()
    private val failures = FailureCache(now)
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "tablet-previews").apply { isDaemon = true }
    }

    @Volatile private var current: String? = null

    /** Tệp xem trước của [key] (dựng nếu chưa có), hoặc null nếu ảnh không còn/không đọc được. */
    fun file(sessionId: String, key: String, saved: SavedInfo, size: PreviewSize): File? {
        if (!SAFE.matches(sessionId) || !SAFE.matches(key)) return null
        return try {
            val target = File(File(dir, sessionId), PreviewSizing.fileName(key, saved.savedAtMs, size))
            if (target.isFile) return target
            val lockKey = "$sessionId/$key/${saved.savedAtMs}"
            if (failures.isBlocked(lockKey)) return null
            synchronized(locks.getOrPut("$sessionId/$key") { Any() }) {
                if (target.isFile) return target
                if (failures.isBlocked(lockKey)) return null
                gate.acquire()
                try {
                    build(sessionId, key, saved, lockKey)
                } finally {
                    gate.release()
                }
                target.takeIf { it.isFile }
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (e: Throwable) {
            failOnce("$sessionId/$key/${saved.savedAtMs}", e)
            null
        }
    }

    /** Dựng trước (lưới 512 px và xem lớn) tuần tự trên luồng nền; bỏ việc nếu Buổi đã đổi. */
    fun warm(sessionId: String, items: List<Pair<String, SavedInfo>>) {
        if (!SAFE.matches(sessionId)) return
        current = sessionId
        for ((key, saved) in items) {
            try {
                executor.execute {
                    if (current != sessionId) return@execute
                    try {
                        file(sessionId, key, saved, PreviewSize.SMALL)
                    } catch (e: Throwable) {
                        failOnce("$sessionId/$key/${saved.savedAtMs}", e)
                    }
                }
            } catch (e: Exception) {
                log("Màn khách: không xếp được việc dựng xem trước: ${e.javaClass.simpleName}")
                return
            }
        }
    }

    /** Xóa cache của mọi Buổi khác [sessionId] (null = xóa hết). */
    fun retainOnly(sessionId: String?) {
        current = sessionId
        try {
            executor.execute {
                try {
                    dir.listFiles().orEmpty().filter { it.name != sessionId }.forEach { it.deleteRecursively() }
                    failures.retain { it.startsWith("$sessionId/") }
                    locks.keys.removeAll { !it.startsWith("$sessionId/") }
                } catch (e: Throwable) {
                    log("Màn khách: không dọn được cache xem trước: ${e.javaClass.simpleName}")
                }
            }
        } catch (e: Exception) {
            log("Màn khách: không xếp được việc dọn cache: ${e.javaClass.simpleName}")
        }
    }

    private fun build(sessionId: String, key: String, saved: SavedInfo, lockKey: String) {
        val folder = File(dir, sessionId)
        var big: Bitmap? = null
        var small: Bitmap? = null
        try {
            if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) throw IOException("Không tạo được thư mục xem trước")
            big = decodeOriented(Uri.parse(saved.uri)) ?: run {
                failOnce(lockKey, IOException("Không giải mã được ảnh đã Lưu"))
                return
            }
            val (lw, lh) = PreviewSizing.fit(big.width, big.height, PreviewSize.LARGE.longEdge)
            if (lw != big.width || lh != big.height) {
                val scaled = Bitmap.createScaledBitmap(big, lw, lh, true)
                if (scaled !== big) {
                    big.recycle()
                    big = scaled
                }
            }
            write(big, File(folder, PreviewSizing.fileName(key, saved.savedAtMs, PreviewSize.LARGE)))
            val (sw, sh) = PreviewSizing.fit(big.width, big.height, PreviewSize.SMALL.longEdge)
            small = if (sw != big.width || sh != big.height) Bitmap.createScaledBitmap(big, sw, sh, true) else big
            write(small, File(folder, PreviewSizing.fileName(key, saved.savedAtMs, PreviewSize.SMALL)))
            folder.listFiles().orEmpty().forEach {
                if (PreviewSizing.isStale(it.name, key, saved.savedAtMs)) it.delete()
            }
            failures.clear(lockKey)
        } catch (e: Throwable) {
            failOnce(lockKey, e)
        } finally {
            if (small != null && small !== big) small.recycle()
            big?.recycle()
        }
    }

    private fun decodeOriented(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = PreviewSizing.sampleSize(bounds.outWidth, bounds.outHeight, PreviewSize.LARGE.longEdge)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val orientation = try {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        return ImageLoader.applyOrientation(bmp, orientation)
    }

    private fun write(bmp: Bitmap, target: File) {
        val part = File(target.parentFile, target.name + ".part")
        try {
            FileOutputStream(part).use { out ->
                if (!bmp.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) throw IOException("Không nén được JPEG")
            }
            if (!part.renameTo(target)) throw IOException("Không đổi tên được tệp xem trước")
        } finally {
            part.delete()
        }
    }

    private fun failOnce(lockKey: String, e: Throwable) {
        if (failures.record(lockKey)) log("Màn khách: không dựng được xem trước: ${e.javaClass.simpleName}")
    }

    private companion object {
        const val MAX_PARALLEL = 2
        const val JPEG_QUALITY = 85
        val SAFE = Regex("[A-Za-z0-9:_-]{1,128}")
    }
}
