package com.tetherlut.app.ui.common

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.MaterialTheme
import com.tetherlut.app.TetherApp
import com.tetherlut.app.media.ImageLoader
import com.tetherlut.edit.lut.LutLibrary
import com.tetherlut.edit.render.RenderKey
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Khóa render hiện tại của ảnh, tính giống hệt `PhotoExporter` (để so với `SavedInfo.renderKey`). */
fun currentRenderKey(s: Session, photoId: String, luts: LutLibrary): String {
    val params = SessionOps.resolvedParams(s, photoId)
    val lutHash = params.lutId?.let { id -> luts.entries.firstOrNull { it.id == id }?.contentHash }
    return RenderKey.of(params, lutHash)
}

/**
 * Ảnh thu nhỏ **đã chỉnh** (cạnh dài 320 px) dựng bằng `OffscreenRenderer`, cache trong bộ nhớ và ở
 * `<buổi>/thumbs/<photoId>_<hash renderKey>.jpg`. Chạy ngoài main thread; mọi lỗi (kể cả hết bộ nhớ) chỉ ghi log.
 */
class Thumbnails(private val app: TetherApp) {
    private val memory = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val gate = Semaphore(2)

    @Volatile private var lastError: String? = null

    suspend fun get(session: Session, photoId: String): Bitmap? = withContext(Dispatchers.IO) {
        try {
            load(session, photoId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logOnce("Ảnh thu nhỏ $photoId lỗi: $e")
            null
        }
    }

    private suspend fun load(session: Session, photoId: String): Bitmap? {
        val photo = session.photos[photoId] ?: return null
        val params = SessionOps.resolvedParams(session, photoId)
        val (key, lut) = app.withLuts { l -> currentRenderKey(session, photoId, l) to params.lutId?.let { l.get(it) } }
        val dir = File(app.store.sessionDir(session.id), "thumbs")
        val file = File(dir, "${photoId}_${sha16(key)}.jpg")
        memory.get(file.path)?.let { return it }
        return gate.withPermit {
            memory.get(file.path)?.let { return@withPermit it }
            val cached = if (file.isFile) BitmapFactory.decodeFile(file.path) else null
            val bmp = cached ?: render(File(app.store.sessionDir(session.id), photo.file), params, lut, file)
            if (bmp != null) memory.put(file.path, bmp)
            bmp
        }
    }

    private suspend fun render(
        original: File,
        params: com.tetherlut.edit.EditParams,
        lut: com.tetherlut.edit.lut.CubeLut?,
        target: File,
    ): Bitmap? {
        val src = scaled(ImageLoader.decodeSampled(original, SIZE))
        val out = try {
            app.renderer().render(src, params, lut)
        } catch (e: CancellationException) {
            src.recycle()
            throw e
        } catch (e: Exception) {
            // GPU hỏng: vẫn hiện ảnh gốc thu nhỏ (không ghi cache đĩa).
            logOnce("Dựng ảnh thu nhỏ lỗi: $e")
            return src
        }
        src.recycle()
        write(out, target)
        return out
    }

    private fun scaled(bmp: Bitmap): Bitmap {
        val long = maxOf(bmp.width, bmp.height)
        if (long <= SIZE) return bmp
        val f = SIZE.toFloat() / long
        val out = Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt().coerceAtLeast(1), (bmp.height * f).toInt().coerceAtLeast(1), true)
        if (out !== bmp) bmp.recycle()
        return out
    }

    private fun write(bmp: Bitmap, target: File) {
        // Thư mục thumbs do SessionStore tạo; không tạo lại cho Buổi vừa bị xóa.
        val dir = target.parentFile?.takeIf { it.isDirectory } ?: return
        val prefix = target.name.substringBefore('_') + "_"
        val part = File(dir, target.name + ".part")
        try {
            FileOutputStream(part).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
                out.flush()
                out.fd.sync()
            }
            if (!part.renameTo(target)) throw java.io.IOException("Không đổi tên được ${part.name}")
        } catch (e: Exception) {
            part.delete()
            logOnce("Không ghi được ảnh thu nhỏ ${target.name}: $e")
            return
        }
        // Bỏ các bản thu nhỏ cũ (renderKey khác) của cùng ảnh.
        dir.listFiles().orEmpty()
            .filter { it.name.startsWith(prefix) && it.name != target.name && !it.name.endsWith(".part") }
            .forEach { it.delete() }
    }

    private fun logOnce(line: String) {
        if (line == lastError) return
        lastError = line
        app.log(line)
    }

    private fun sha16(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(16)

    companion object {
        const val SIZE = 320
    }
}

/** Ảnh thu nhỏ đã chỉnh của [photoId]; tải lại khi thông số hiệu lực của ảnh đổi. */
@Composable
fun PhotoThumbnail(thumbnails: Thumbnails, session: Session, photoId: String, modifier: Modifier = Modifier) {
    val params = runCatching { SessionOps.resolvedParams(session, photoId) }.getOrNull()
    val bitmap by produceState<Bitmap?>(null, session.id, photoId, params) {
        value = thumbnails.get(session, photoId)
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = session.photos[photoId]?.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}
