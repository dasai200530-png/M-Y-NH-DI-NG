package com.tetherlut.app.media

import android.graphics.Bitmap
import com.tetherlut.app.TetherApp
import com.tetherlut.app.beauty.BeautyNeeds
import com.tetherlut.app.beauty.PatchApplier
import com.tetherlut.app.beauty.PatchLayers
import com.tetherlut.app.render.PhotoCrops
import com.tetherlut.app.render.RenderInput
import com.tetherlut.app.render.RenderKeys
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.BeautyPlanner
import com.tetherlut.edit.beauty.PersonMask
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Dựng một ảnh đã chỉnh (vá → làm đẹp → màu → hiệu ứng) từ ảnh gốc của Buổi, cùng đường với Lưu ảnh đơn.
 * Dùng cho ô của ảnh ghép; phần "phân tích làm đẹp khi Lưu" của màn sửa nằm ở [analysisFor].
 */
class PhotoRenderer(private val app: TetherApp) {
    /** Kết quả phân tích dùng cho Lưu: khóa phân tích, kế hoạch làm đẹp (null khi không có làm đẹp), mặt nạ người (khi xóa phông). */
    class SaveAnalysis(val key: String, val plan: BeautyPlan?, val person: PersonMask?)

    /**
     * Phân tích ảnh [photo] (chạy nếu chưa có, cùng quy tắc cần dáng người với màn sửa) rồi dựng kế hoạch làm đẹp và mặt
     * nạ người cho [params]. Null khi phân tích hoặc dựng kế hoạch lỗi (đã log): khi đó vẫn dựng, không làm đẹp / không
     * xóa phông. Người gọi tự kiểm tra [BeautyNeeds.needAnalysis] trước.
     */
    suspend fun analysisFor(session: Session, photo: Photo, params: EditParams): SaveAnalysis? =
        try {
            val original = File(app.store.sessionDir(session.id), photo.file)
            app.analysis.get(session.id, photo.id, original, BeautyNeeds.needBodies(params))?.let { (analysis, mask) ->
                withContext(Dispatchers.Default) {
                    val plan = if (RenderKeys.hasBeauty(params)) BeautyPlanner.plan(analysis, mask, params) else null
                    val person = if (params[Adjust.BG_BLUR] != 0f) BeautyNeeds.personMask(plan, analysis, mask) else null
                    SaveAnalysis(analysis.key, plan, person)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            app.log("Lưu ảnh ${photo.id}: không dựng được làm đẹp: $t")
            null
        }

    /** [RenderInput] đầy đủ cho [photo] với [params]: LUT, kế hoạch làm đẹp và mặt nạ người (khi cần phân tích). */
    suspend fun renderInputFor(session: Session, photo: Photo, params: EditParams): RenderInput {
        val lut = params.lutId?.let { id -> app.withLuts { it.get(id) } }
        val analysis = if (BeautyNeeds.needAnalysis(params)) analysisFor(session, photo, params) else null
        return RenderInput(params, lut, analysis?.plan, analysis?.person)
    }

    /**
     * Dựng ảnh [photoId] với mọi chỉnh sửa hiện tại, cạnh dài tối đa [maxLongEdge] (không phóng to quá ảnh gốc). Người
     * gọi thu hồi bitmap trả về. Ném khi ảnh không còn hoặc không giải mã / dán vá được.
     */
    suspend fun render(session: Session, photoId: String, maxLongEdge: Int): Bitmap {
        val photo = session.photos[photoId] ?: throw IllegalStateException("Không còn ảnh này")
        val params = SessionOps.resolvedParams(session, photoId)
        val original = File(app.store.sessionDir(session.id), photo.file)
        val decoded = withContext(Dispatchers.IO) {
            ImageLoader.decodeSampled(original, maxLongEdge, mutable = params.patches.isNotEmpty())
        }
        val applied = withContext(Dispatchers.IO) {
            PatchApplier.apply(decoded, photo.id, params.patches, app.patchStore(session.id), app::log)
        }
        var src = applied.bitmap
        try {
            PatchLayers.requireAllApplied(applied.skipped)
            src = fit(src, maxLongEdge)
            val input = renderInputFor(session, photo, params)
            val renderer = app.renderer()
            val rendered = try {
                renderer.render(src, input)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                if (input.beauty == null || input.beauty.isIdentity) throw t
                app.log("Dựng ảnh ${photo.displayName}: lượt làm đẹp lỗi, dựng không làm đẹp: $t")
                renderer.render(src, RenderInput(params, input.lut, null, input.person))
            }
            // Cắt và xoay thẳng của ảnh (ghép, video, gửi khách dùng đúng khung đã cắt).
            return PhotoCrops.apply(rendered, params.activeCrop)
        } finally {
            src.recycle()
        }
    }

    /** Thu nhỏ [src] về cạnh dài [maxLongEdge] nếu lớn hơn (thu hồi [src] khi trả bản mới). */
    private suspend fun fit(src: Bitmap, maxLongEdge: Int): Bitmap {
        val longEdge = maxOf(src.width, src.height)
        if (longEdge <= maxLongEdge) return src
        val k = maxLongEdge.toDouble() / longEdge
        return withContext(Dispatchers.Default) {
            Bitmap.createScaledBitmap(
                src,
                (src.width * k).roundToInt().coerceAtLeast(1),
                (src.height * k).roundToInt().coerceAtLeast(1),
                true,
            ).also { if (it !== src) src.recycle() }
        }
    }
}
