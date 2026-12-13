package com.tetherlut.app.template

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.core.content.ContextCompat
import com.tetherlut.app.logo.LogoStore
import com.tetherlut.app.media.ExportGate
import com.tetherlut.app.media.ExportNaming
import com.tetherlut.app.media.ImageLoader
import com.tetherlut.app.media.MediaStoreWriter
import com.tetherlut.app.media.PhotoRenderer
import com.tetherlut.app.render.RenderKeys
import com.tetherlut.edit.logo.LogoLayout
import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.render.ExportSizing
import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.store.LogoSettings
import com.tetherlut.edit.template.Template
import com.tetherlut.edit.store.SessionStore
import com.tetherlut.edit.store.SettingsStore
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
    private val lutEntries: () -> List<LutEntry>,
    private val analysisKey: (sessionId: String, photoId: String) -> String?,
    private val log: (String) -> Unit,
) {
    /** Một lần lưu ảnh ghép tại một thời điểm: mỗi ô dựng lại cả ảnh gốc nên rất nặng bộ nhớ. */
    private val gate = ExportGate.mutex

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
            val bmp = renderBitmap(session, collage, template, template.width, now, logo)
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
            return SavedInfo(uri.toString(), keyFor(session, collage, logo?.let { LogoLayout.key(it.second) }) ?: "", now)
        } finally {
            tmp.delete()
        }
    }

    /**
     * Dựng ảnh ghép cho video: như lúc lưu nhưng không logo, không ô giữ chỗ, không ghi thư viện. Không khóa
     * [ExportGate]: người gọi (VideoJob) đã giữ khóa cho từng ảnh. Người gọi recycle bitmap.
     */
    suspend fun renderForVideo(session: Session, collage: Collage, outW: Int): Bitmap {
        val template = templates.all().firstOrNull { it.template.id == collage.templateId }?.template
            ?: throw IllegalStateException("Không tìm thấy mẫu ghép ${collage.templateId}")
        return renderBitmap(session, collage, template, outW, System.currentTimeMillis(), null)
    }

    private suspend fun renderBitmap(
        session: Session,
        collage: Collage,
        template: Template,
        outW: Int,
        now: Long,
        logo: Pair<Bitmap, LogoSettings>?,
    ): Bitmap {
        // Ảnh đã bị xóa khỏi Buổi (hoặc mất tệp): ô đó coi như trống.
        fun photoFile(photoId: String): File? =
            session.photos[photoId]?.let { File(store.sessionDir(session.id), it.file) }?.takeIf { it.exists() }
        CollageRendererLogic.requireFilled(template, collage.slots.filterValues { photoFile(it.photoId) != null }.keys)
        // Cùng ngân sách bộ nhớ với lưu ảnh đơn: ảnh ra và ảnh trong ô (mỗi lần một ô) đều nằm trong đó.
        val mem = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mem)
        val maxPixels = ExportSizing.maxPixels(mem.availMem)
        return CollageRenderer.render(
            template, collage, outW, session.name, now,
            photo = { photoId, longEdge -> photoFile(photoId)?.let { photos.render(session, photoId, longEdge) } },
            image = { name -> templates.image(template.id, name) },
            logo = logo,
            placeholders = false,
            photoSize = { photoId -> photoFile(photoId)?.let { f -> withContext(Dispatchers.IO) { ImageLoader.orientedSize(f) } } },
            maxPixels = maxPixels,
        )
    }

    /**
     * Khóa hiện tại của [collage] (null khi không còn mẫu): so với `collage.saved?.renderKey` để biết "đã đổi sau khi lưu".
     * Rẻ: không dựng ảnh, khóa phân tích lấy từ bộ nhớ đệm như chỉ báo của ảnh đơn.
     */
    fun currentKey(session: Session, collage: Collage): String? {
        val logo = settings.get().logo
        val logoKey = if (logo.onSave && logo.fileHash != null) LogoLayout.key(logo) else null
        return keyFor(session, collage, logoKey)
    }

    private fun keyFor(session: Session, collage: Collage, logoKey: String?): String? {
        val template = templates.all().firstOrNull { it.template.id == collage.templateId }?.template ?: return null
        val slotKeys = collage.slots.mapValues { (_, s) ->
            if (session.photos[s.photoId] == null) {
                null
            } else {
                RenderKeys.current(session, s.photoId, lutEntries(), null) { analysisKey(session.id, s.photoId) }
            }
        }
        return CollageRendererLogic.key(collage, templates.fingerprint(template), slotKeys, logoKey)
    }
}
