package com.tetherlut.app.beauty

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.app.ActivityManager
import android.content.Context
import com.tetherlut.edit.inpaint.ImageResize
import com.tetherlut.edit.inpaint.InpaintRegion
import com.tetherlut.edit.inpaint.LamaFill
import com.tetherlut.edit.inpaint.LamaNet
import java.io.FileInputStream
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Mạng LaMa có thể dừng giữa chừng từ luồng khác. [run] bị dừng thì ném lỗi. */
interface LamaEngine : LamaNet {
    /** Máy còn đủ bộ nhớ trống để chạy mạng. */
    fun hasRoom(): Boolean

    /** Dừng lần [run] đang chạy (không có gì đang chạy thì bỏ qua). Gọi được từ mọi luồng. */
    fun stop()
}

/**
 * LaMa chạy trên máy bằng ONNX Runtime, không gửi ảnh đi đâu. Mô hình (93 MB) nằm trong APK và được đọc thẳng từ đó.
 * Lúc chạy cần khoảng 800 MB bộ nhớ native nên mỗi lần xóa đều nạp rồi nhả ngay, không giữ lại.
 */
class OnnxLama(private val context: Context) : LamaEngine {
    private val lock = Any()
    private var active: OrtSession.RunOptions? = null

    override fun hasRoom(): Boolean {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        return !info.lowMemory && info.availMem >= info.threshold + NEEDED_BYTES
    }

    override fun stop() {
        synchronized(lock) { active?.setTerminate(true) }
    }

    override fun run(image: FloatArray, mask: FloatArray): FloatArray {
        val env = OrtEnvironment.getEnvironment()
        val side = LamaFill.SIDE.toLong()
        val options = OrtSession.RunOptions()
        // Đăng ký trước khi nạp mô hình: bấm Hủy lúc đang nạp thì lần chạy dừng ngay khi bắt đầu.
        synchronized(lock) { active = options }
        try {
            val model = context.assets.openFd(ASSET).use { fd ->
                FileInputStream(fd.fileDescriptor).use { it.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength) }
            }
            return OrtSession.SessionOptions().use { so ->
                so.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
                so.setCPUArenaAllocator(false) // trả bộ nhớ ngay sau khi chạy
                env.createSession(model, so).use { session ->
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(image), longArrayOf(1, 3, side, side)).use { img ->
                        OnnxTensor.createTensor(env, FloatBuffer.wrap(mask), longArrayOf(1, 1, side, side)).use { m ->
                            session.run(mapOf("image" to img, "mask" to m), options).use { result ->
                                val buf = (result.get(0) as OnnxTensor).floatBuffer
                                FloatArray(buf.remaining()).also { buf.get(it) }
                            }
                        }
                    }
                }
            }
        } finally {
            synchronized(lock) { active = null }
            options.close()
        }
    }

    companion object {
        const val ASSET = "models/lama.onnx"
        private const val NEEDED_BYTES = 900L * 1024 * 1024
    }
}

/**
 * Bộ vá của "Xóa vật thể" và "Chấm mụn": vùng nhỏ dùng PatchMatch (nhanh, giữ nguyên vân nền), vùng lớn dùng LaMa
 * ([suitsLama]). LaMa lỗi hoặc máy thiếu bộ nhớ thì quay về PatchMatch và báo qua [notice], không làm hỏng thao tác.
 */
class ObjectFiller(
    private val lama: LamaEngine,
    private val log: (String) -> Unit,
    private val notice: (String) -> Unit = {},
    private val progress: (Float) -> Unit = {},
) : RegionFiller {
    override val maxWorkSide: Int = MAX_SIDE

    override suspend fun fill(pixels: IntArray, w: Int, h: Int, mask: ByteArray): IntArray? {
        if (!suitsLama(w, h, mask)) return patchMatch(pixels, w, h, mask)
        if (!lama.hasRoom()) {
            log("Xóa vật thể: không đủ bộ nhớ trống cho LaMa, dùng PatchMatch")
            notice(LOW_MEMORY_MESSAGE)
            return patchMatch(pixels, w, h, mask)
        }
        return try {
            withLama(pixels, w, h, mask)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            // Dừng mạng khi hủy cũng ném lỗi: lúc đó phải thoát ra như một lần hủy, không vá tiếp.
            currentCoroutineContext().ensureActive()
            log("Xóa vật thể: LaMa lỗi ${t::class.java.simpleName}, dùng PatchMatch")
            notice(FAILED_MESSAGE)
            patchMatch(pixels, w, h, mask)
        }
    }

    private suspend fun withLama(pixels: IntArray, w: Int, h: Int, mask: ByteArray): IntArray = coroutineScope {
        // Mạng không báo tiến độ: tự nhích dần theo thời gian, không bao giờ tới phần của các bước sau.
        val ticker = launch {
            var t = 0f
            while (true) {
                progress(LamaFill.NET_SHARE * (1f - exp(-t / TICK_SCALE_S)))
                delay(TICK_MS)
                t += TICK_MS / 1000f
            }
        }
        val stopper = launch {
            try {
                awaitCancellation()
            } finally {
                lama.stop()
            }
        }
        try {
            val job = coroutineContext
            LamaFill.fill(pixels, w, h, mask, lama, isCancelled = { !job.isActive }) { p ->
                ticker.cancel()
                progress(p)
            }
        } finally {
            ticker.cancel()
            stopper.cancel()
        }
    }

    /** PatchMatch nhận tối đa [InpaintRegion.MAX_WORK_SIDE]; lớn hơn thì thu lại rồi phóng kết quả về cỡ cũ. */
    private suspend fun patchMatch(pixels: IntArray, w: Int, h: Int, mask: ByteArray): IntArray? {
        val pm = PatchMatchFiller(progress)
        val scale = pm.maxWorkSide.toFloat() / max(w, h)
        if (scale >= 1f) return pm.fill(pixels, w, h, mask)
        val sw = (w * scale).roundToInt().coerceAtLeast(1)
        val sh = (h * scale).roundToInt().coerceAtLeast(1)
        val small = pm.fill(Resample.downColors(pixels, w, h, sw, sh), sw, sh, Resample.downMask(mask, w, h, sw, sh)) ?: return null
        return ImageResize.bilinear(small, sw, sh, w, h)
    }

    companion object {
        /** LaMa giữ được nét ở cỡ lớn hơn PatchMatch vì chỉ dò mảnh ở 512 px. */
        const val MAX_SIDE = 2560

        /** Vật có cạnh dài từ mức này (điểm ảnh gốc) mới đáng chờ LaMa. */
        const val MIN_LAMA_SIDE = 256

        /** Vùng che chiếm hơn phần này của khung làm việc thì LaMa không đủ nền để đoán (ra mảng xám). */
        const val MAX_LAMA_SHARE = 0.33f

        private const val TICK_MS = 250L
        private const val TICK_SCALE_S = 8f

        const val LOW_MEMORY_MESSAGE = "Máy đang thiếu bộ nhớ trống nên xóa bằng cách thường, vật to có thể còn dấu"
        const val FAILED_MESSAGE = "Bộ xóa vật to không chạy được, đã xóa bằng cách thường"

        fun suitsLama(w: Int, h: Int, mask: ByteArray): Boolean {
            var l = w
            var t = h
            var r = -1
            var b = -1
            var n = 0
            for (y in 0 until h) for (x in 0 until w) if (mask[y * w + x].toInt() != 0) {
                n++
                if (x < l) l = x
                if (x > r) r = x
                if (y < t) t = y
                if (y > b) b = y
            }
            return n > 0 && max(r - l, b - t) + 1 >= MIN_LAMA_SIDE && n <= MAX_LAMA_SHARE * w * h
        }
    }
}
