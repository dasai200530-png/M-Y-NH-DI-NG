package com.tetherlut.app.drive

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.tetherlut.edit.drive.DriveBody
import java.io.FileNotFoundException

/** Thân yêu cầu là đúng file JPEG đã Lưu trong MediaStore, đọc theo luồng (không nạp cả file vào bộ nhớ). */
object MediaStoreBody {
    /** Null khi không mở được (ảnh đã bị xóa khỏi thư viện, mất quyền). */
    fun of(resolver: ContentResolver, uri: String): DriveBody? {
        val parsed = try {
            Uri.parse(uri)
        } catch (e: Exception) {
            return null
        }
        val length = sizeOf(resolver, parsed) ?: return null
        val type = contentType(try { resolver.getType(parsed) } catch (e: Exception) { null })
        return DriveBody(type, length) {
            resolver.openInputStream(parsed) ?: throw FileNotFoundException("uri")
        }
    }

    /** ảnh hoặc video giữ nguyên; mọi thứ khác (kể cả null) là `image/jpeg`. */
    fun contentType(resolverType: String?): String =
        if (resolverType != null && (resolverType.startsWith("image/") || resolverType.startsWith("video/"))) resolverType
        else "image/jpeg"

    private fun sizeOf(resolver: ContentResolver, uri: Uri): Long? {
        try {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) {
                    val size = c.getLong(0)
                    if (size > 0) return size
                }
            }
        } catch (e: Exception) {
            // fall through to the file descriptor
        }
        return try {
            resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }?.takeIf { it > 0 }
        } catch (e: Exception) {
            null
        }
    }
}
