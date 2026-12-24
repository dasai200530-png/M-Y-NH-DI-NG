package com.tetherlut.app.ui.common

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.MaterialTheme
import com.tetherlut.app.TetherApp
import com.tetherlut.app.beauty.AnalysisStatus
import com.tetherlut.app.beauty.BeautyNeeds
import com.tetherlut.app.beauty.PatchApplier
import com.tetherlut.app.media.ImageLoader
import com.tetherlut.app.render.PhotoCrops
import com.tetherlut.app.render.RenderInput
import com.tetherlut.app.render.RenderKeys
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.AdjustGroup
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.BeautyPlanner
import com.tetherlut.edit.beauty.CategoryMask
import com.tetherlut.edit.beauty.PhotoAnalysis
import com.tetherlut.edit.beauty.PersonMask
import com.tetherlut.edit.lut.CubeLut
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Ảnh thu nhỏ **đã chỉnh** (cạnh dài 320 px) dựng bằng `OffscreenRenderer`, cache trong bộ nhớ và ở
 * `<buổi>/thumbs/<photoId>_<hash renderKey>.jpg`. Làm đẹp chỉ dùng kết quả phân tích đã có
 * (`AnalysisRepository.cached`), không tự phân tích hàng loạt. Chạy ngoài main thread; mọi lỗi (kể cả hết bộ nhớ)
 * chỉ ghi log.
 *
 * Ảnh xem to ([getLarge], cạnh dài 1600 px) đi cùng đường dựng nhưng chỉ giữ vài ảnh gần nhất trong bộ nhớ, không ghi đĩa.
 */
class Thumbnails(private val app: TetherApp) {
    private val memory = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val large = LruCache<String, Bitmap>(LARGE_KEPT)
    private val lutMemory = LruCache<String, Bitmap>(LUT_KEPT)
    private val lutSources = LruCache<String, Bitmap>(LUT_SOURCES)
    private val gate = Semaphore(2)
    private val lutGate = Mutex()
    private val analyzeGate = Mutex()
    private val upgradeTried = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    @Volatile private var lastError: String? = null

    /** Trạng thái phân tích theo ảnh: ảnh thu nhỏ có làm đẹp dựng lại khi phân tích xong. */
    val analysisStatus: StateFlow<Map<String, AnalysisStatus>> get() = app.analysis.status

    suspend fun get(session: Session, photoId: String): Bitmap? = get(session, photoId, SIZE)

    /** Bản xem to, đủ nét cho cả chiều ngang máy tính bảng. Lỗi → null (người gọi giữ ảnh nhỏ). */
    suspend fun getLarge(session: Session, photoId: String): Bitmap? = get(session, photoId, LARGE)

    /** Ảnh chưa chỉnh, cùng khung cắt với ảnh đã chỉnh để so được trước / sau. */
    suspend fun getOriginal(session: Session, photoId: String): Bitmap? =
        get(session, photoId, LARGE) { EditParams(null, emptyMap(), crop = it.crop) }

    /**
     * Ô xem thử ảnh [photoId] với LUT [lutId] (null = Gốc): chỉ phần màu và hiệu ứng, không làm đẹp, cho nhanh.
     * Ảnh nguồn nhỏ của vài ảnh gần nhất giữ trong bộ nhớ nên cả dải màu chỉ đọc file một lần.
     */
    suspend fun getLut(session: Session, photoId: String, lutId: String?): Bitmap? = withContext(Dispatchers.IO) {
        guarded(photoId) {
            val photo = session.photos[photoId] ?: return@guarded null
            val params = lutPreviewParams(SessionOps.resolvedParams(session, photoId), lutId)
            val (key, lut) = app.withLuts { l -> RenderKeys.of(params, l.entries) { null } to lutId?.let { l.get(it) } }
            val path = "$photoId/$key"
            lutMemory.get(path) ?: lutGate.withLock {
                lutMemory.get(path) ?: run {
                    val src = lutSources.get(photoId) ?: scaled(
                        ImageLoader.decodeSampled(File(app.store.sessionDir(session.id), photo.file), LUT_SIZE), LUT_SIZE,
                    ).also { lutSources.put(photoId, it) }
                    app.renderer().render(src, RenderInput(params, lut, null)).also { lutMemory.put(path, it) }
                }
            }
        }
    }

    /**
     * Ảnh cần kết quả phân tích (làm đẹp, xóa phông) mà chưa có thì phân tích. Mỗi lúc một ảnh: chụp liên tiếp thì
     * ảnh đã lướt qua thôi không phân tích nữa, chỉ ảnh đang xem được làm.
     */
    suspend fun analyze(session: Session, photoId: String) {
        val photo = session.photos[photoId] ?: return
        val params = SessionOps.resolvedParams(session, photoId)
        if (!BeautyNeeds.needAnalysis(params)) return
        analyzeGate.withLock {
            withContext(Dispatchers.IO + NonCancellable) {
                if (app.analysis.cachedKey(session.id, photoId) != null) return@withContext
                val file = File(app.store.sessionDir(session.id), photo.file)
                app.analysis.get(session.id, photoId, file, BeautyNeeds.needBodies(params))
            }
        }
    }

    private suspend fun get(
        session: Session,
        photoId: String,
        size: Int,
        params: (EditParams) -> EditParams = { it },
    ): Bitmap? = withContext(Dispatchers.IO) { guarded(photoId) { load(session, photoId, size, params) } }

    private inline fun guarded(photoId: String, block: () -> Bitmap?): Bitmap? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logOnce("Ảnh thu nhỏ $photoId lỗi: $e")
            null
        }

    private suspend fun load(session: Session, photoId: String, size: Int, change: (EditParams) -> EditParams): Bitmap? {
        val photo = session.photos[photoId] ?: return null
        val params = change(SessionOps.resolvedParams(session, photoId))
        val hasBeauty = RenderKeys.hasBeauty(params)
        // Cần dáng người (R5, cùng quy tắc với màn sửa và Lưu) mà kết quả đã lưu là v1: phân tích lại một lần.
        // Tối đa một lần mỗi ảnh trong một lần chạy app: nếu lần đó lỗi (vẫn v1) thì không thử lại mỗi lần dựng ảnh nhỏ.
        if (hasBeauty && BeautyNeeds.needBodies(params) && app.analysis.needsBodyUpgrade(session.id, photoId) &&
            upgradeTried.add("${session.id}/$photoId")
        ) {
            app.analysis.get(session.id, photoId, File(app.store.sessionDir(session.id), photo.file), needBodies = true)
        }
        // Làm đẹp hoặc Xóa phông (mặt nạ người) cần kết quả phân tích đã có; hiệu ứng khác thì không.
        val analysisKey = if (BeautyNeeds.needAnalysis(params)) app.analysis.cachedKey(session.id, photoId) else null
        val (key, lut) = app.withLuts { l -> RenderKeys.of(params, l.entries) { analysisKey } to params.lutId?.let { l.get(it) } }
        val dir = File(app.store.sessionDir(session.id), "thumbs")
        val file = File(dir, "${photoId}_${sha16(key)}.jpg")
        val small = size == SIZE
        val memory = if (small) memory else large
        memory.get(file.path)?.let { return it }
        return gate.withPermit {
            memory.get(file.path)?.let { return@withPermit it }
            val cached = if (small && file.isFile) BitmapFactory.decodeFile(file.path) else null
            if (cached != null) {
                memory.put(file.path, cached)
                return@withPermit cached
            }
            val analysis = analysisKey?.let { app.analysis.cached(session.id, photoId) }
            val beauty = if (hasBeauty) analysis?.let { beautyPlan(photoId, it, params) } else null
            val wantsBg = params[Adjust.BG_BLUR] != 0f
            val person = if (wantsBg) analysis?.let { (a, m) -> BeautyNeeds.personMask(beauty, a, m) } else null
            // Khóa có làm đẹp / xóa phông mà không dựng được kế hoạch / mặt nạ: chỉ hiện bản thiếu phần đó, không cache
            // dưới khóa có phân tích (cả đĩa lẫn bộ nhớ), để lần sau thử lại.
            val cacheable = analysisKey == null || ((!hasBeauty || beauty != null) && (!wantsBg || analysis != null))
            val original = File(app.store.sessionDir(session.id), photo.file)
            val bmp = render(session.id, photoId, original, size, params, lut, beauty, person, file.takeIf { cacheable && small })
            if (bmp != null && cacheable) memory.put(file.path, bmp)
            bmp
        }
    }

    /** Kế hoạch làm đẹp từ kết quả phân tích đã lưu; lỗi → null (ảnh thu nhỏ chỉ chỉnh màu). */
    private fun beautyPlan(photoId: String, analysis: Pair<PhotoAnalysis, CategoryMask>, params: EditParams): BeautyPlan? = try {
        BeautyPlanner.plan(analysis.first, analysis.second, params)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        logOnce("Ảnh thu nhỏ $photoId: không dựng được làm đẹp: $e")
        null
    }

    private suspend fun render(
        sessionId: String,
        photoId: String,
        original: File,
        size: Int,
        params: EditParams,
        lut: CubeLut?,
        beauty: BeautyPlan?,
        person: PersonMask?,
        target: File?,
    ): Bitmap? {
        // Mảnh vá dán lên ảnh đã xoay và thu nhỏ, trước lượt dựng.
        val src = PatchApplier.apply(
            scaled(ImageLoader.decodeSampled(original, size, params.patches.isNotEmpty()), size),
            photoId, params.patches, app.patchStore(sessionId), app::log,
        ).bitmap
        val out = try {
            app.renderer().render(src, RenderInput(params, lut, beauty, person))
        } catch (e: CancellationException) {
            src.recycle()
            throw e
        } catch (e: Exception) {
            logOnce("Dựng ảnh thu nhỏ lỗi: $e")
            // Làm đẹp lỗi: thử chỉ chỉnh màu; GPU hỏng hẳn: vẫn hiện ảnh gốc thu nhỏ. Không ghi cache đĩa.
            val fallback = if (beauty == null && person == null) src else colorOnly(src, params, lut)
            return PhotoCrops.apply(fallback, params.activeCrop)
        }
        src.recycle()
        val cropped = PhotoCrops.apply(out, params.activeCrop)
        target?.let { write(cropped, it) }
        return cropped
    }

    private suspend fun colorOnly(src: Bitmap, params: EditParams, lut: CubeLut?): Bitmap = try {
        app.renderer().render(src, RenderInput(params, lut, null)).also { src.recycle() }
    } catch (e: CancellationException) {
        src.recycle()
        throw e
    } catch (e: Exception) {
        logOnce("Dựng ảnh thu nhỏ lỗi: $e")
        src
    }

    private fun scaled(bmp: Bitmap, size: Int): Bitmap {
        val long = maxOf(bmp.width, bmp.height)
        if (long <= size) return bmp
        val f = size.toFloat() / long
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
        const val LARGE = 1600

        /** Số ảnh xem to giữ trong bộ nhớ (khoảng 7 MB mỗi ảnh), kể cả ảnh gốc để so. */
        private const val LARGE_KEPT = 4

        /** Ô xem thử màu: khoảng 70 KB mỗi ô. */
        private const val LUT_SIZE = 160
        private const val LUT_KEPT = 120
        private const val LUT_SOURCES = 4

        /** Thông số cho ô xem thử màu: bỏ mọi thứ cần phân tích ảnh hoặc chỉ thấy khi phóng to. */
        internal fun lutPreviewParams(p: EditParams, lutId: String?): EditParams = EditParams(
            lutId = lutId,
            values = p.values.filterKeys { it.group != AdjustGroup.BEAUTY && it != Adjust.BG_BLUR },
            locals = p.locals,
        )
    }
}

/** Ảnh thu nhỏ đã chỉnh của [photoId]; tải lại khi thông số hiệu lực của ảnh đổi hoặc ảnh vừa phân tích xong. */
@Composable
fun PhotoThumbnail(thumbnails: Thumbnails, session: Session, photoId: String, modifier: Modifier = Modifier) {
    val params = runCatching { SessionOps.resolvedParams(session, photoId) }.getOrNull()
    val status by thumbnails.analysisStatus.collectAsState()
    val analyzed = status[photoId] == AnalysisStatus.DONE
    val bitmap by produceState<Bitmap?>(null, session.id, photoId, params, analyzed) {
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

/**
 * Ảnh xem to của [photoId]. Chuyển sang ảnh khác: hiện ngay bản nhỏ rồi thay bằng bản nét. Cùng ảnh mà đổi màu: giữ bản nét cũ
 * tới khi bản nét mới dựng xong, để ảnh không chớp mờ. Null khi chưa có gì để hiện.
 */
@Composable
fun rememberLargePhoto(thumbnails: Thumbnails, session: Session, photoId: String): Bitmap? {
    val params = runCatching { SessionOps.resolvedParams(session, photoId) }.getOrNull()
    val status by thumbnails.analysisStatus.collectAsState()
    val analyzed = status[photoId] == AnalysisStatus.DONE
    val shown by produceState<Pair<String, Bitmap?>>(photoId to null, session.id, photoId, params, analyzed) {
        if (value.first != photoId || value.second == null) value = photoId to thumbnails.get(session, photoId)
        val sharp = thumbnails.getLarge(session, photoId) ?: thumbnails.get(session, photoId)
        if (sharp != null) value = photoId to sharp
    }
    return shown.second
}

/** Ảnh gốc chưa chỉnh của [photoId] khi [active]; null khi không cần hoặc chưa đọc xong. */
@Composable
fun rememberOriginalPhoto(thumbnails: Thumbnails, session: Session, photoId: String, active: Boolean): Bitmap? {
    val bitmap by produceState<Bitmap?>(null, session.id, photoId, active) {
        value = null
        if (active) value = thumbnails.getOriginal(session, photoId)
    }
    return bitmap.takeIf { active }
}

/** Phân tích ảnh đang xem nếu chỉnh của nó cần (ảnh mới về mang sẵn làm đẹp của ảnh trước). */
@Composable
fun AnalyzeForPhoto(thumbnails: Thumbnails, session: Session, photoId: String) {
    val needed = runCatching { BeautyNeeds.needAnalysis(SessionOps.resolvedParams(session, photoId)) }.getOrDefault(false)
    LaunchedEffect(session.id, photoId, needed) {
        if (!needed) return@LaunchedEffect
        delay(ANALYZE_DELAY_MS) // chụp liên tiếp: chờ ảnh đứng yên rồi mới phân tích
        thumbnails.analyze(session, photoId)
    }
}

private const val ANALYZE_DELAY_MS = 300L

/** Ô xem thử ảnh [photoId] với một LUT ([lutId] null = Gốc). */
@Composable
fun LutThumbnail(thumbnails: Thumbnails, session: Session, photoId: String, lutId: String?, modifier: Modifier = Modifier) {
    val params = runCatching { Thumbnails.lutPreviewParams(SessionOps.resolvedParams(session, photoId), lutId) }.getOrNull()
    // Giữ ô cũ tới khi ô mới dựng xong để dải màu không nháy đen mỗi lần có ảnh mới.
    val bitmap by produceState<Bitmap?>(null, session.id, photoId, params) {
        thumbnails.getLut(session, photoId, lutId)?.let { value = it }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        bitmap?.let {
            Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        }
    }
}

/** Hiện trọn [bitmap] (không cắt), khung ôm theo tỉ lệ ảnh và cao tối đa [maxHeight]. */
@Composable
fun LargePhoto(
    bitmap: Bitmap?,
    description: String?,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val ratio = bitmap?.let { it.width.toFloat() / it.height } ?: 1.5f
    Box(modifier.heightIn(max = maxHeight).aspectRatio(ratio).background(MaterialTheme.colorScheme.surfaceVariant)) {
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = description,
                contentScale = ContentScale.Fit,
                modifier = Modifier.matchParentSize(),
            )
        }
        overlay()
    }
}
