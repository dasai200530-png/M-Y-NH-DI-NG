package com.tetherlut.app.film

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.LruCache
import com.tetherlut.app.TetherApp
import com.tetherlut.app.logo.LogoPainter
import com.tetherlut.app.render.RenderInput
import com.tetherlut.app.beauty.SkinModels
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.beauty.CropRect
import com.tetherlut.edit.beauty.LiveSkin
import com.tetherlut.edit.film.FilmClip
import com.tetherlut.edit.film.FilmPlacement
import com.tetherlut.edit.film.FilmProject
import com.tetherlut.edit.film.UnitRect
import com.tetherlut.edit.lut.CubeLut
import com.tetherlut.edit.video.PxRect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Hình đứng của phim: khung đang xem và ảnh nhỏ của từng clip. Cùng cách đặt khung và cùng màu với [FilmPainter]. */
class FilmStills(private val app: TetherApp, private val probe: FilmProbe) {
    private val thumbs = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    // Mỗi lần mở một clip 4K tốn vài chục MB bộ giải mã: làm lần lượt.
    private val gate = Mutex()

    suspend fun raw(clip: FilmClip, ms: Long, exact: Boolean): Bitmap? = gate.withLock { probe.frame(clip, ms, EDGE, exact) }

    suspend fun thumb(clip: FilmClip): Bitmap? {
        val key = "${clip.uri}|${clip.inMs / 500}"
        thumbs.get(key)?.let { return it }
        return gate.withLock {
            thumbs.get(key) ?: probe.frame(clip, clip.inMs, THUMB_EDGE, exact = false)?.also { thumbs.put(key, it) }
        }
    }

    /** Đặt [raw] vào khung của phim, chưa có màu. */
    suspend fun place(raw: Bitmap, clip: FilmClip, p: FilmProject): Bitmap = withContext(Dispatchers.Default) {
        val (w, h) = size(p)
        val place = FilmPlacement.place(raw.width, raw.height, w, h, p.fit, clip.focusX, clip.focusY)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        place.backdrop?.let { r ->
            // Thu nhỏ rồi phóng lại từng nấc gấp đôi là một bản mờ rẻ, mịn, đủ để xem trước.
            fun sized(div: Int) = Bitmap.createBitmap((w / div).coerceAtLeast(2), (h / div).coerceAtLeast(2), Bitmap.Config.ARGB_8888)
            var small = sized(4)
            Canvas(small).drawBitmap(raw, px(r, raw), Rect(0, 0, small.width, small.height), paint)
            for (div in intArrayOf(8, 16, 32, 64, 32, 16, 8, 4)) {
                val next = sized(div)
                Canvas(next).drawBitmap(small, null, Rect(0, 0, next.width, next.height), paint)
                small = next
            }
            canvas.drawBitmap(small, null, Rect(0, 0, w, h), paint)
            canvas.drawColor(BACKDROP_SHADE)
        }
        canvas.drawBitmap(raw, px(place.src, raw), rect(place.dst), paint)
        out
    }

    /** Mặt nạ da của khung [placed] do [place] trả về; [area] từ hàm [area]. Ném lỗi khi máy không chạy được bộ nhận dạng. */
    suspend fun skin(models: SkinModels, placed: Bitmap, area: CropRect): LiveSkin? =
        withContext(Dispatchers.Default) { FilmSkin.still(models, placed, area) }

    /** Phần thật của clip trong khung [placed], ngoài đó là nền mờ. */
    fun area(raw: Bitmap, placed: Bitmap, clip: FilmClip, p: FilmProject): CropRect =
        FilmPlacement.place(raw.width, raw.height, placed.width, placed.height, p.fit, clip.focusX, clip.focusY).dst
            .let { CropRect(it.x, it.y, it.w, it.h) }

    /** [placed] sau làm đẹp, màu, LUT, hiệu ứng và logo; không dựng được thì trả chính nó. */
    suspend fun paint(placed: Bitmap, params: EditParams, lut: CubeLut?, logo: Bitmap?, skin: LiveSkin? = null): Bitmap = withContext(Dispatchers.Default) {
        val out = try {
            app.renderer().render(placed, RenderInput(params, lut, skin?.plan(params)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            app.log("Phim: không dựng được hình xem trước: ${e.javaClass.simpleName}")
            placed
        }
        if (logo == null) return@withContext out
        val target = if (out === placed || !out.isMutable) out.copy(Bitmap.Config.ARGB_8888, true) else out
        LogoPainter.draw(target, logo, app.settings.get().logo)
        target
    }

    private fun px(r: UnitRect, b: Bitmap) =
        Rect((r.x0 * b.width).toInt(), (r.y0 * b.height).toInt(), (r.x1 * b.width).toInt(), (r.y1 * b.height).toInt())

    private fun rect(r: PxRect) = Rect(r.x, r.y, r.x + r.w, r.y + r.h)

    companion object {
        private const val EDGE = 1280
        private const val THUMB_EDGE = 200
        private const val PREVIEW_EDGE = 960
        private const val BACKDROP_SHADE = 0x61000000

        /** Cỡ hình xem trước của [p] (số chẵn). */
        fun size(p: FilmProject, edge: Int = PREVIEW_EDGE): Pair<Int, Int> {
            val f = p.frame
            val long = maxOf(f.w, f.h)
            return (f.w * edge / long / 2 * 2) to (f.h * edge / long / 2 * 2)
        }
    }
}
