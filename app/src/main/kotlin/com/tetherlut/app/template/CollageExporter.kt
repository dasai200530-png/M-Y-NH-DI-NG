package com.tetherlut.app.template

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.core.content.ContextCompat
import com.tetherlut.app.logo.LogoStore
import com.tetherlut.app.media.ExportNaming
import com.tetherlut.app.media.MediaStoreWriter
import com.tetherlut.app.media.PhotoRenderer
import com.tetherlut.edit.logo.LogoLayout
import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.store.LogoSettings
import com.tetherlut.edit.store.SessionStore
import com.tetherlut.edit.store.SettingsStore
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Dựng ảnh ghép ở cỡ của mẫu và lưu vào thư viện ảnh, cùng thư mục Buổi với ảnh đơn. */
class CollageExporter(
    private val context: Context,
    private val templates: TemplateStore,
    private val photos: PhotoRenderer,
    private val logos: LogoStore,
    private val settings: SettingsStore,
    private val store: SessionStore,
    private val log: (String) -> Unit,
) {
    /** Một lần lưu ảnh ghép tại một thời điểm: mỗi ô dựng lại cả ảnh gốc nên rất nặng bộ nhớ. */
    private val gate = Mutex()

    /**
     * Lưu [collage] của [session]: ném `IllegalStateException("Còn ô chưa có ảnh")` khi còn ô trống (kể cả ô trỏ tới ảnh
     * đã bị xóa). Ghi đè bản đã lưu của chính ảnh ghép này nếu còn. Người gọi cập nhật `Collage.saved`.
     */
    suspend fun save(session: Session, collage: Collage): SavedInfo = gate.withLock { saveLocked(session, collage) }

    private suspend fun saveLocked(session: Session, collage: Collage): SavedInfo {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            throw IllegalStateException("Chưa được cấp quyền ghi vào bộ nhớ để lưu ảnh")
        }
        val template = templates.all().firstOrNull { it.template.id == collage.templateId }?.template
            ?: throw IllegalStateException("Không tìm thấy mẫu ghép ${collage.templateId}")
        val now = System.currentTimeMillis()
        // Logo vẽ lên ảnh ghép sau cùng; không có logo (tắt, chưa chọn, tệp hỏng) thì khóa cũng không có.
        val logoSettings = settings.get().logo
        var logo: Pair<Bitmap, LogoSettings>? = null
        if (logoSettings.onSave) {
            logo = try {
                withContext(Dispatchers.IO) { logos.load() }?.let { it to logoSettings }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("Lưu ảnh ghép: không in được logo: $e")
                null
            }
        }
        val tmp = File(context.cacheDir, "collage-${UUID.randomUUID()}.jpg")
        try {
            val bmp = CollageRenderer.render(
                template, collage, template.width, session.name, now,
                photo = { photoId, longEdge ->
                    // Ảnh đã bị xóa khỏi Buổi (hoặc mất tệp): ô đó coi như trống.
                    val p = session.photos[photoId]
                    if (p == null || !File(store.sessionDir(session.id), p.file).exists()) {
                        null
                    } else {
                        photos.render(session, photoId, longEdge)
                    }
                },
                image = { name -> templates.image(template.id, name) },
                logo = logo,
                placeholders = false,
            )
            try {
                withContext(Dispatchers.IO) {
                    tmp.outputStream().use { out -> check(bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)) { "Nén JPEG thất bại" } }
                }
            } finally {
                bmp.recycle()
            }
            val uri = withContext(Dispatchers.IO) {
                MediaStoreWriter.write(
                    context.contentResolver, tmp, CollageRendererLogic.fileName(session.name, now),
                    ExportNaming.relativePath(session.name), now, collage.saved?.uri, log,
                )
            }
            log("Đã lưu ảnh ghép ${collage.id} -> $uri")
            return SavedInfo(uri.toString(), renderKey(collage, logo?.second), now)
        } finally {
            tmp.delete()
        }
    }

    /**
     * Khóa nội dung ảnh ghép (mẫu, ảnh/zoom/dịch từng ô, chữ, logo) để biết "đã đổi sau khi lưu". Chưa tính chỉnh sửa
     * bên trong từng ảnh của ô.
     */
    private fun renderKey(c: Collage, logo: LogoSettings?): String {
        val sb = StringBuilder("collage1|").append(c.templateId)
        c.slots.toSortedMap().forEach { (i, s) -> sb.append("|$i:${s.photoId},${s.zoom},${s.panX},${s.panY}") }
        c.texts.toSortedMap().forEach { (k, v) -> sb.append("|t:$k=$v") }
        if (logo != null) sb.append("|logo:").append(LogoLayout.key(logo))
        return MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
    }
}
