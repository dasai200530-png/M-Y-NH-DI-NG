package com.tetherlut.app.media

import android.Manifest
import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.tetherlut.app.beauty.PatchApplier
import com.tetherlut.app.beauty.PatchLayers
import com.tetherlut.app.render.OffscreenRenderer
import com.tetherlut.app.render.RenderInput
import com.tetherlut.app.render.RenderKeys
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.PersonMask
import com.tetherlut.edit.inpaint.PatchStore
import com.tetherlut.edit.lut.LutLibrary
import com.tetherlut.edit.render.ExportSizing
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.store.SessionStore
import com.tetherlut.edit.store.SettingsStore
import com.tetherlut.edit.logo.LogoLayout
import com.tetherlut.app.logo.LogoPainter
import com.tetherlut.app.logo.LogoStore
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

object ExportNaming {
    private val FORBIDDEN = Regex("[/\\\\:*?\"<>|]")

    /** "DSC01234.JPG" -> "DSC01234_TL.jpg". */
    fun fileName(displayName: String): String {
        val dot = displayName.lastIndexOf('.')
        val base = if (dot > 0) displayName.substring(0, dot) else displayName
        return "${base}_TL.jpg"
    }

    /** "X_TL.jpg" -> "X_TL.jpg" if free, else "X_TL (2).jpg", "X_TL (3).jpg", ... */
    fun uniqueName(fileName: String, exists: (String) -> Boolean): String {
        if (!exists(fileName)) return fileName
        val dot = fileName.lastIndexOf('.')
        val base = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        var n = 2
        while (exists("$base ($n)$ext")) n++
        return "$base ($n)$ext"
    }

    fun relativePath(sessionName: String): String {
        val clean = sessionName.replace(FORBIDDEN, "").trim().trimEnd('.')
        return if (clean.isEmpty()) "Pictures/TetherLUT" else "Pictures/TetherLUT/$clean"
    }
}

data class ExportResult(val saved: SavedInfo, val downscaledToMp: Int?, val beautyDropped: Boolean = false)

class PhotoExporter(
    private val context: Context,
    private val renderer: OffscreenRenderer,
    private val luts: LutLibrary,
    private val store: SessionStore,
    private val settings: SettingsStore,
    private val logos: LogoStore,
    private val log: (String) -> Unit,
) {
    /** Một lần xuất tại một thời điểm cho cả app: mỗi lần tính cỡ ảnh từ bộ nhớ trống lúc nó thực sự chạy. */
    private val exportGate = Mutex()

    /**
     * Xuất [photo] với [params] và kế hoạch làm đẹp [beauty] (null = không làm đẹp) dựng từ kết quả phân tích có
     * khóa [analysisKey]. Nếu lượt làm đẹp lỗi khi dựng, ảnh được dựng lại không làm đẹp và
     * [ExportResult.beautyDropped] = true (khóa ghi lại khi đó không có khóa phân tích). [person] = mặt nạ người cho
     * Xóa phông (null = bỏ qua xóa phông); [analysisKey] có khi đã có kết quả phân tích, dù chỉ để xóa phông.
     */
    suspend fun save(
        session: Session,
        photo: Photo,
        params: EditParams,
        beauty: BeautyPlan? = null,
        analysisKey: String? = null,
        person: PersonMask? = null,
    ): ExportResult = exportGate.withLock { saveLocked(session, photo, params, beauty, analysisKey, person) }

    private suspend fun saveLocked(
        session: Session,
        photo: Photo,
        params: EditParams,
        beauty: BeautyPlan?,
        analysisKey: String?,
        person: PersonMask?,
    ): ExportResult {
        val original = File(store.sessionDir(session.id), photo.file)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            throw IllegalStateException("Chưa được cấp quyền ghi vào bộ nhớ để lưu ảnh")
        }
        val mem = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mem)
        val maxPixels = ExportSizing.maxPixels(mem.availMem)

        val lut = params.lutId?.let { luts.get(it) }

        val tmp = File(context.cacheDir, "export-${UUID.randomUUID()}.jpg")
        var downscaled: Int? = null
        var beautyDropped = false
        try {
            val (decoded, sample) = try {
                withContext(Dispatchers.IO) { ImageLoader.decodeForExport(original, maxPixels, params.patches.isNotEmpty()) }
            } catch (e: IllegalStateException) {
                log("Lưu ${photo.displayName} thất bại: ${e.message}")
                throw e
            }
            // Mảnh vá (xóa vật thể) dán lên ảnh đã xoay, ở đúng độ phân giải xuất, trước mọi lượt dựng.
            val applied = withContext(Dispatchers.IO) {
                PatchApplier.apply(decoded, photo.id, params.patches, PatchStore(store.sessionDir(session.id), log), log)
            }
            val src = applied.bitmap
            // Khác xem trước: ảnh lưu ra không được lặng lẽ thiếu vùng đã xóa (khóa render sẽ ghi là có) → Lưu thất bại.
            try {
                PatchLayers.requireAllApplied(applied.skipped)
            } catch (e: IllegalStateException) {
                src.recycle()
                log("Lưu ${photo.displayName} thất bại: không áp được mảnh vá ${applied.skipped}")
                throw e
            }
            val rendered: Bitmap = try {
                try {
                    renderer.render(src, RenderInput(params, lut, beauty, person))
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    if (beauty == null || beauty.isIdentity) throw t
                    log("Lưu ${photo.displayName}: lượt làm đẹp lỗi, lưu không làm đẹp: $t")
                    beautyDropped = true
                    renderer.render(src, RenderInput(params, lut, null, person))
                }
            } finally {
                src.recycle()
            }
            // Logo vẽ lên ảnh đã dựng, trước khi nén JPEG; không có logo (tắt, chưa chọn, tệp hỏng) thì khóa cũng không có.
            var logoKey: String? = null
            val logoSettings = settings.get().logo
            if (logoSettings.onSave) {
                try {
                    val logo = withContext(Dispatchers.IO) { logos.load() }
                    if (logo != null) {
                        LogoPainter.draw(rendered, logo, logoSettings)
                        logoKey = LogoLayout.key(logoSettings)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("Lưu ${photo.displayName}: không in được logo: $e")
                }
            }
            try {
                if (sample > 1) {
                    downscaled = (rendered.width.toLong() * rendered.height / 1_000_000.0).roundToInt()
                    log("Ảnh ${photo.displayName} quá lớn, xuất ở ${downscaled} MP (sample=$sample)")
                }
                withContext(Dispatchers.IO) {
                    writeJpeg(rendered, tmp)
                    try {
                        copyExif(original, tmp)
                    } catch (e: Exception) {
                        // Điểm ảnh đã xoay đúng: ảnh không EXIF vẫn hiển thị đúng. Ghi lại JPEG sạch phòng khi
                        // saveAttributes hỏng giữa chừng.
                        log("Không chép được EXIF cho ${photo.displayName}, lưu ảnh không EXIF: $e")
                        writeJpeg(rendered, tmp)
                    }
                }
            } finally {
                rendered.recycle()
            }
            val uri = withContext(Dispatchers.IO) { writeToMediaStore(session, photo, tmp) }
            val renderKey = RenderKeys.of(params, luts.entries, logoKey) { if (beautyDropped) null else analysisKey }
            val info = SavedInfo(uri.toString(), renderKey, System.currentTimeMillis())
            log("Đã lưu ${photo.displayName} -> $uri")
            return ExportResult(info, downscaled, beautyDropped)
        } finally {
            tmp.delete()
        }
    }

    private fun writeJpeg(bitmap: Bitmap, file: File) {
        file.outputStream().use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)) { "Nén JPEG thất bại" }
        }
    }

    private fun copyExif(from: File, to: File) {
        val src = ExifInterface(from.path)
        val dst = ExifInterface(to.path)
        for (tag in COPIED_TAGS) src.getAttribute(tag)?.let { dst.setAttribute(tag, it) }
        dst.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        dst.setAttribute(ExifInterface.TAG_SOFTWARE, "TetherLUT")
        dst.saveAttributes()
    }

    private fun writeToMediaStore(session: Session, photo: Photo, file: File): Uri {
        val resolver = context.contentResolver
        photo.saved?.uri?.let { s ->
            val existing = Uri.parse(s)
            try {
                resolver.openOutputStream(existing, "wt")?.use { out -> file.inputStream().use { it.copyTo(out) } }
                    ?: throw java.io.FileNotFoundException()
                return existing
            } catch (e: Exception) {
                log("Không ghi đè được $s (${e.message}), tạo mục mới")
            }
        }
        var name = ExportNaming.fileName(photo.displayName)
        val rel = ExportNaming.relativePath(session.name)
        var dir: File? = null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // API 28 MediaProvider does not auto-rename on a clashing DATA path.
            val d = File(Environment.getExternalStorageDirectory(), rel).also { it.mkdirs() }
            dir = d
            name = ExportNaming.uniqueName(name) { File(d, it).exists() }
        }
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.DATE_TAKEN, photo.captureTimeMs)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, rel)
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

    private companion object {
        val COPIED_TAGS = listOf(
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_OFFSET_TIME,
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
            ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_LENS_MODEL,
            ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_TIMESTAMP,
            ExifInterface.TAG_GPS_DATESTAMP,
        )
    }
}
