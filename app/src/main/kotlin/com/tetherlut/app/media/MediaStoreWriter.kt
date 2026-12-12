package com.tetherlut.app.media

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Ghi một tệp JPEG đã có vào thư viện ảnh (MediaStore); dùng chung cho ảnh đơn và ảnh ghép. */
object MediaStoreWriter {
    /**
     * Ghi [file] vào thư viện. [replaceUri] (mục đã lưu trước đó) được ghi đè nếu còn; không thì tạo mục mới tên
     * [displayName] trong [relativePath] (API 28: tự đổi tên khi trùng). [dateTakenMs] là `DATE_TAKEN` của mục mới.
     */
    fun write(
        resolver: ContentResolver,
        file: File,
        displayName: String,
        relativePath: String,
        dateTakenMs: Long,
        replaceUri: String?,
        log: (String) -> Unit = {},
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
        var name = displayName
        var dir: File? = null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // API 28 MediaProvider does not auto-rename on a clashing DATA path.
            val d = File(Environment.getExternalStorageDirectory(), relativePath).also { it.mkdirs() }
            dir = d
            name = ExportNaming.uniqueName(name) { File(d, it).exists() }
        }
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.DATE_TAKEN, dateTakenMs)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            } else {
                @Suppress("DEPRECATION")
                put(MediaStore.Images.Media.DATA, File(dir!!, name).path)
            }
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Không tạo được mục ảnh trong thư viện")
        try {
            resolver.openOutputStream(uri, "wt")!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }
}
