package com.tetherlut.app.media

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Ghi một tệp (JPEG hoặc MP4) đã có vào thư viện (MediaStore); dùng chung cho ảnh đơn, ảnh ghép và video. */
object MediaStoreWriter {
    fun isVideo(mime: String): Boolean = mime.startsWith("video/")

    /**
     * Ghi [file] vào thư viện. [replaceUri] (mục đã lưu trước đó) được ghi đè nếu còn; không thì tạo mục mới tên
     * [displayName] trong [relativePath] (API 28: tự đổi tên khi trùng, thư mục ngoài `Pictures`/`Movies` theo
     * [relativePath]). [mime] video ghi vào bộ sưu tập Video (kèm [durationMs]); còn lại là ảnh.
     * [dateTakenMs] là `DATE_TAKEN` của mục mới.
     */
    fun write(
        resolver: ContentResolver,
        file: File,
        displayName: String,
        relativePath: String,
        dateTakenMs: Long,
        replaceUri: String?,
        log: (String) -> Unit = {},
        mime: String = "image/jpeg",
        durationMs: Long? = null,
    ): Uri {
        replaceUri?.let { s ->
            val existing = Uri.parse(s)
            try {
                resolver.openOutputStream(existing, "wt")?.use { out -> file.inputStream().use { it.copyTo(out) } }
                    ?: throw java.io.FileNotFoundException()
                return existing
            } catch (e: Exception) {
                log("Không ghi đè được $s (${e.message}), tạo mục mới")
            }
        }
        val video = isVideo(mime)
        var name = displayName
        var dir: File? = null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // API 28 MediaProvider does not auto-rename on a clashing DATA path.
            val d = File(Environment.getExternalStorageDirectory(), relativePath).also { it.mkdirs() }
            dir = d
            name = ExportNaming.uniqueName(name) { File(d, it).exists() }
        }
        val values = ContentValues().apply {
            if (video) {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, mime)
                put(MediaStore.Video.Media.DATE_TAKEN, dateTakenMs)
                durationMs?.let { put(MediaStore.Video.Media.DURATION, it) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, relativePath)
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                } else {
                    @Suppress("DEPRECATION")
                    put(MediaStore.Video.Media.DATA, File(dir!!, name).path)
                }
            } else {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, mime)
                put(MediaStore.Images.Media.DATE_TAKEN, dateTakenMs)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                } else {
                    @Suppress("DEPRECATION")
                    put(MediaStore.Images.Media.DATA, File(dir!!, name).path)
                }
            }
        }
        val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val uri = resolver.insert(collection, values)
            ?: throw IllegalStateException(if (video) "Không tạo được mục video trong thư viện" else "Không tạo được mục ảnh trong thư viện")
        try {
            resolver.openOutputStream(uri, "wt")!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // IS_PENDING has the same column name for Images and Video.
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }
}
