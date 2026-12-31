package com.tetherlut.app.film

import android.graphics.Bitmap
import com.tetherlut.app.beauty.SkinModels
import com.tetherlut.edit.beauty.CropRect
import com.tetherlut.edit.beauty.FaceBox
import com.tetherlut.edit.beauty.FaceData
import com.tetherlut.edit.beauty.FarFaces
import com.tetherlut.edit.beauty.LiveSkin
import com.tetherlut.edit.beauty.SkinProb
import com.tetherlut.edit.beauty.SkinTracker
import java.io.Closeable
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/** Không làm đẹp được khung hình (thiếu bộ nhớ, máy không chạy được mô hình…). */
class SkinFailure(cause: Throwable) : RuntimeException("Làm đẹp video lỗi: ${cause.javaClass.simpleName}", cause)

/**
 * Mặt nạ da cho dòng khung hình của một clip.
 *
 * Bản [live] = false (tạo video, hình đứng): mỗi khung đo xong mới vẽ, lỗi thì ném [SkinFailure].
 * Bản [live] = true (phát thử): đo trên luồng riêng, khung nào chưa đo kịp thì dùng mặt nạ gần nhất để hình không khựng;
 * lỗi thì báo [onError] một lần rồi phát tiếp không làm đẹp.
 *
 * Mặt được đo ở mọi khung. Bộ tách da chậm hơn nhiều nên chạy song song, vài khung một lần ([SkinTracker] lấy đường viền từ
 * màu của từng khung). [wants], [update], [drop] và [close] gọi trên cùng một luồng.
 */
class FilmSkin(
    private val models: SkinModels,
    private val live: Boolean,
    private val log: (String) -> Unit = {},
    private val onError: () -> Unit = {},
) : Closeable {
    private val tracker = SkinTracker()
    private val cutter: ExecutorService = thread("da-video")
    private val worker: ExecutorService? = if (live) thread("lam-dep-video") else null

    private class Cut(val job: Future<SkinProb>, val argb: IntArray, val w: Int, val h: Int, val frame: Long)

    private var pending: Cut? = null
    private var frame = 0L
    private var lastCut = 0L
    private var lastFind = 0L
    private var spentNs = 0L
    @Volatile private var closed = false

    // Chỉ dùng khi phát thử.
    private var busy: Future<LiveSkin>? = null
    private var stale = false
    private var latest: LiveSkin? = null
    private var broken = false

    /** Có cần đưa khung hình mới vào không: phát thử thì chỉ khi đã đo xong khung trước. */
    fun wants(): Boolean {
        if (broken) return false
        val b = busy ?: return true
        if (!b.isDone) return false
        busy = null
        try {
            val done = b.get()
            if (!stale) latest = done
        } catch (e: ExecutionException) {
            broken = true
            latest = null
            log("Phim: phát thử không làm đẹp được: ${e.cause?.javaClass?.simpleName}")
            onError()
        }
        stale = false
        return !broken
    }

    /** Mặt nạ mới nhất, null khi chưa có. */
    fun current(): LiveSkin? = latest

    /**
     * Đưa khung [bitmap] vào. Phát thử thì trả ngay mặt nạ đang có và giữ [bitmap] tới khi [wants] lại là true; nơi gọi không
     * được đổi nó trong lúc đó. [area] = phần thật của clip trong khung, ngoài đó là nền mờ.
     */
    fun update(bitmap: Bitmap, area: CropRect): LiveSkin? {
        val w = worker
        if (w == null) {
            latest = try {
                analyze(bitmap, area)
            } catch (e: Throwable) {
                if (e is InterruptedException) Thread.currentThread().interrupt()
                throw SkinFailure(if (e is ExecutionException) e.cause ?: e else e)
            }
        } else if (!broken) {
            busy = w.submit<LiveSkin> { analyze(bitmap, area) }
        }
        return latest
    }

    /** Sang clip khác: mặt nạ cũ không còn đúng chỗ. */
    fun drop() {
        latest = null
        stale = busy != null
    }

    private fun analyze(bitmap: Bitmap, area: CropRect): LiveSkin {
        val started = System.nanoTime()
        val w = bitmap.width
        val h = bitmap.height
        val argb = IntArray(w * h)
        bitmap.getPixels(argb, 0, w, 0, 0, w, h)
        val fresh = tracker.isCut(argb, w, h)
        if (fresh) {
            tracker.reset()
            pending?.job?.cancel(false)
            pending = null
        }
        frame++

        val faces = ArrayList<FaceData>()
        for (box in tracker.boxes(w, h)) open().face(bitmap, box)?.let { faces += it }
        val wait = if (tracker.faceCount == 0 || tracker.lost) FIND_MISSING else FIND_NEW
        if (fresh || frame - lastFind >= wait) {
            lastFind = frame
            val seen = open().boxes(bitmap).filter { inside(it, area) && it.size >= MIN_FACE * maxOf(w, h) }
            for (box in FarFaces.pick(seen, faces.map { FarFaces.boxOf(it, w, h) }, MAX_FACES)) {
                open().face(bitmap, box)?.let { faces += it }
            }
        }
        tracker.faces(faces, w, h)

        pending?.let { p ->
            if (p.job.isDone || frame - p.frame >= CUT_LATEST) {
                pending = null
                tracker.skin(p.job.get(), p.argb, p.w, p.h)
            }
        }
        if (fresh || pending == null && frame - lastCut >= CUT_EVERY) {
            lastCut = frame
            val square = Bitmap.createScaledBitmap(bitmap, SkinModels.SKIN_SIDE, SkinModels.SKIN_SIDE, true)
            val job = cutter.submit<SkinProb> { open().skin(square) }
            // Đầu cảnh thì đợi luôn, nếu không vài khung đầu chỉ có mặt được làm đẹp, tay và cổ thì chưa.
            if (fresh) tracker.skin(job.get(), argb, w, h) else pending = Cut(job, argb, w, h, frame)
        }
        return tracker.masks(argb, w, h, area).also { spentNs += System.nanoTime() - started }
    }

    /** Đã đóng thì không gọi mô hình nữa, kẻo nó tự nạp lại sau khi vừa trả bộ nhớ. */
    private fun open(): SkinModels = if (closed) throw CancellationException() else models

    private fun inside(b: FaceBox, a: CropRect): Boolean {
        val x = b.x + b.w / 2
        val y = b.y + b.h / 2
        return x >= a.x && x < a.x + a.w && y >= a.y && y < a.y + a.h
    }

    override fun close() {
        closed = true
        if (frame > 1) log("Phim: làm đẹp $frame khung, trung bình ${spentNs / frame / 1_000_000} ms mỗi khung")
        worker?.shutdownNow()
        cutter.shutdownNow()
        // Bộ nhớ của mô hình do nơi khác giữ và tự khóa; ở đây chỉ chờ gọn một chút.
        if (!live) runCatching { cutter.awaitTermination(1, TimeUnit.SECONDS) }
    }

    private fun thread(name: String): ExecutorService =
        Executors.newSingleThreadExecutor { r -> Thread(r, name).apply { isDaemon = true } }

    companion object {
        /** Cạnh dài của khung hình đem đo. */
        const val EDGE = 640
        private const val MAX_FACES = 6

        /** Mặt nhỏ hơn chừng này của khung thì không đo điểm nữa, vẫn được làm mịn theo vùng da. */
        private const val MIN_FACE = 0.03f
        private const val FIND_NEW = 12L
        private const val FIND_MISSING = 4L
        private const val CUT_EVERY = 4L
        private const val CUT_LATEST = 8L

        /** Cỡ khung đem đo cho hình [w] × [h]. */
        fun size(w: Int, h: Int): Pair<Int, Int> {
            val k = minOf(1f, EDGE.toFloat() / maxOf(w, h))
            return maxOf(1, Math.round(w * k)) to maxOf(1, Math.round(h * k))
        }

        /** Đo một hình đứng. */
        fun still(models: SkinModels, image: Bitmap, area: CropRect): LiveSkin? {
            val (w, h) = size(image.width, image.height)
            val small = Bitmap.createScaledBitmap(image, w, h, true)
            return FilmSkin(models, live = false).use { it.update(small, scaled(area, image.width, image.height, w, h)) }
        }

        fun scaled(a: CropRect, fromW: Int, fromH: Int, w: Int, h: Int): CropRect {
            val x = a.x * w / fromW
            val y = a.y * h / fromH
            return CropRect(x, y, (a.x + a.w) * w / fromW - x, (a.y + a.h) * h / fromH - y)
        }
    }
}
