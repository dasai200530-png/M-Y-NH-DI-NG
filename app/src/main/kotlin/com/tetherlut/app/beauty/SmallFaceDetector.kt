package com.tetherlut.app.beauty

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import com.tetherlut.edit.beauty.CropRect
import com.tetherlut.edit.beauty.FaceBox
import com.tetherlut.edit.beauty.YuNet
import java.io.Closeable
import java.nio.FloatBuffer

/**
 * Tìm khuôn mặt nhỏ bằng YuNet (230 KB, chạy trên máy). Mô hình nạp ở lần dùng đầu và giữ lại tới [close].
 * Không an toàn đa luồng: chỉ dùng trên một luồng.
 */
class SmallFaceDetector(private val context: Context, private val log: (String) -> Unit) : Closeable {
    private var session: OrtSession? = null

    /** Các mặt trong vùng [area] của [bitmap], theo điểm ảnh của cả [bitmap]. */
    fun detect(bitmap: Bitmap, area: CropRect = CropRect(0, 0, bitmap.width, bitmap.height)): List<FaceBox> {
        val px = IntArray(area.w * area.h)
        bitmap.getPixels(px, 0, area.w, area.x, area.y, area.w, area.h)
        val env = OrtEnvironment.getEnvironment()
        val net = session ?: open(env).also { session = it }
        val side = YuNet.SIDE.toLong()
        val input = FloatBuffer.wrap(YuNet.input(px, area.w, area.h))
        return OnnxTensor.createTensor(env, input, longArrayOf(1, 3, side, side)).use { image ->
            net.run(mapOf("input" to image)).use { out ->
                fun read(name: String) = YuNet.STRIDES.map { stride ->
                    val b = (out.get("${name}_$stride").get() as OnnxTensor).floatBuffer
                    FloatArray(b.remaining()).also { b.get(it) }
                }
                YuNet.decode(read("cls"), read("obj"), read("bbox"), area.w, area.h)
                    .map { it.copy(x = it.x + area.x, y = it.y + area.y) }
            }
        }
    }

    private fun open(env: OrtEnvironment): OrtSession {
        val model = context.assets.open(ASSET).use { it.readBytes() }
        return OrtSession.SessionOptions().use { so ->
            so.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            env.createSession(model, so)
        }.also { log("ONNX Runtime: nạp $ASSET") }
    }

    override fun close() {
        session?.close()
        session = null
    }

    private companion object {
        const val ASSET = "models/yunet.onnx"
    }
}
