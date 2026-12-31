package com.tetherlut.app.media

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.tetherlut.edit.session.ExifTime
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.store.SessionStore
import java.io.File
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ImportOutcome(val photos: List<Photo>, val failed: List<String>)

/** Thời gian tệp do nhà cung cấp trả về (ms) và tên cột đã dùng (để ghi log). */
private data class FileTime(val ms: Long, val source: String)

class PhotoImporter(
    private val context: Context,
    private val store: SessionStore,
    private val log: (String) -> Unit,
) {
    suspend fun import(sessionId: String, uris: List<Uri>, nowMs: Long): ImportOutcome = withContext(Dispatchers.IO) {
        val dir = store.originalsDir(sessionId).also { it.mkdirs() }
        val photos = mutableListOf<Photo>()
        val failed = mutableListOf<String>()
        for (uri in uris) {
            val name = queryName(uri) ?: uri.lastPathSegment ?: uri.toString()
            try {
                photos += importOne(dir, uri, name, queryFileTime(uri), nowMs)
            } catch (e: Exception) {
                log("Nhập ảnh $name lỗi: $e")
                failed += name
            }
        }
        ImportOutcome(photos, failed)
    }

    private fun importOne(dir: File, uri: Uri, name: String, fileTime: FileTime?, nowMs: Long): Photo {
        val ext = extensionFor(context.contentResolver.getType(uri), name)
            ?: throw IllegalArgumentException("Định dạng không hỗ trợ")
        val id = UUID.randomUUID().toString()
        val target = File(dir, "$id.$ext")
        val part = File(dir, "$id.$ext.part")
        try {
            context.contentResolver.openInputStream(uri)!!.use { input ->
                part.outputStream().use { out ->
                    input.copyTo(out)
                    out.flush()
                    out.fd.sync()
                }
            }
            check(part.renameTo(target)) { "Không đổi tên được tệp" }
        } finally {
            part.delete()
        }
        try {
            val exifMs = try {
                val exif = ExifInterface(target.path)
                ExifTime.parse(
                    exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
                    exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
                    ZoneId.systemDefault(),
                )
            } catch (e: Exception) {
                log("Nhập ảnh $name: không đọc được EXIF: $e")
                null
            }
            // Must decode: reject files that are not readable images.
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(target.path, bounds)
            require(bounds.outWidth > 0) { "Không đọc được ảnh" }
            val modifiedMs = fileTime?.ms
            // Cùng thứ tự ưu tiên với ExifTime.captureTime.
            val source = when {
                exifMs != null -> "EXIF"
                fileTime != null && fileTime.ms > 0 -> fileTime.source
                else -> "thời điểm nhập"
            }
            log("Nhập ảnh $name: giờ chụp lấy từ $source")
            return Photo(
                id = id,
                file = "originals/${target.name}",
                displayName = name,
                source = PhotoSource.LIBRARY,
                captureTimeMs = ExifTime.captureTime(exifMs, modifiedMs, nowMs),
                addedAtMs = nowMs,
            )
        } catch (e: Exception) {
            target.delete()
            throw e
        }
    }

    /** Tên hiển thị; truy vấn riêng để một cột thời gian bị từ chối không làm mất tên. */
    private fun queryName(uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 && !c.isNull(it) }?.let { c.getString(it) }
        }
    } catch (e: Exception) {
        log("Nhập ảnh: không đọc được tên tệp $uri: $e")
        null
    }

    /**
     * Thời gian tệp: thử lần lượt DATE_TAKEN (ms), DATE_MODIFIED (giây), COLUMN_LAST_MODIFIED (ms), mỗi cột một
     * truy vấn riêng (nhà cung cấp có thể từ chối cột lạ); lấy giá trị dương đầu tiên.
     */
    private fun queryFileTime(uri: Uri): FileTime? {
        // Images.ImageColumns.DATE_TAKEN = MediaColumns.DATE_TAKEN ("datetaken"), có từ API 1 (minSdk 28).
        queryLong(uri, MediaStore.Images.ImageColumns.DATE_TAKEN)?.takeIf { it > 0 }
            ?.let { return FileTime(it, "DATE_TAKEN") }
        queryLong(uri, MediaStore.MediaColumns.DATE_MODIFIED)?.takeIf { it > 0 }
            ?.let { return FileTime(it * 1000, "DATE_MODIFIED") }
        queryLong(uri, DocumentsContract.Document.COLUMN_LAST_MODIFIED)?.takeIf { it > 0 }
            ?.let { return FileTime(it, "LAST_MODIFIED") }
        return null
    }

    private fun queryLong(uri: Uri, column: String): Long? = try {
        context.contentResolver.query(uri, arrayOf(column), null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            c.getColumnIndex(column).takeIf { it >= 0 && !c.isNull(it) }?.let { c.getLong(it) }
        }
    } catch (e: Exception) {
        log("Nhập ảnh: không đọc được cột $column của $uri: $e")
        null
    }

    private fun extensionFor(mime: String?, name: String): String? {
        when (mime?.lowercase()) {
            "image/jpeg", "image/jpg" -> return "jpg"
            "image/heic", "image/heif" -> return "heic"
            "image/png" -> return "png"
            "image/webp" -> return "webp"
        }
        if (mime != null && mime != "application/octet-stream") return null
        return when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "jpg"
            "heic", "heif" -> "heic"
            "png" -> "png"
            "webp" -> "webp"
            else -> null
        }
    }
}
