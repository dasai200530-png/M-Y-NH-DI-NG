package com.tetherlut.app.media

import android.content.Context
import android.net.Uri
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

class PhotoImporter(private val context: Context, private val store: SessionStore) {
    suspend fun import(sessionId: String, uris: List<Uri>, nowMs: Long): ImportOutcome = withContext(Dispatchers.IO) {
        val dir = store.originalsDir(sessionId).also { it.mkdirs() }
        val photos = mutableListOf<Photo>()
        val failed = mutableListOf<String>()
        for (uri in uris) {
            val meta = queryMeta(uri)
            val name = meta.first ?: uri.lastPathSegment ?: uri.toString()
            try {
                photos += importOne(dir, uri, name, meta.second, nowMs)
            } catch (e: Exception) {
                failed += name
            }
        }
        ImportOutcome(photos, failed)
    }

    private fun importOne(dir: File, uri: Uri, name: String, modifiedMs: Long?, nowMs: Long): Photo {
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
            } catch (_: Exception) {
                null
            }
            // Must decode: reject files that are not readable images.
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(target.path, bounds)
            require(bounds.outWidth > 0) { "Không đọc được ảnh" }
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

    /** Display name and DATE_MODIFIED (ms) when the provider offers them. */
    private fun queryMeta(uri: Uri): Pair<String?, Long?> = try {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_MODIFIED),
            null, null, null,
        )?.use { c ->
            if (!c.moveToFirst()) return@use null to null
            val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { c.getString(it) }
            val m = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED).takeIf { it >= 0 && !c.isNull(it) }
                ?.let { c.getLong(it) * 1000 }
            n to m
        } ?: (null to null)
    } catch (_: Exception) {
        null to null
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
