package com.tetherlut.edit.beauty

import kotlinx.serialization.Serializable

/** Chỉ số 33 điểm dáng của MediaPipe Pose (chỉ những điểm dùng đến). */
object PoseMesh {
    const val COUNT = 33
    const val L_SHOULDER = 11
    const val R_SHOULDER = 12
    const val L_ELBOW = 13
    const val R_ELBOW = 14
    const val L_WRIST = 15
    const val R_WRIST = 16
    const val L_HIP = 23
    const val R_HIP = 24
    const val L_KNEE = 25
    const val R_KNEE = 26
    const val L_ANKLE = 27
    const val R_ANKLE = 28

    /** Một điểm "thấy được" khi `visibility` ≥ ngưỡng này. */
    const val VISIBLE_MIN = 0.5f
}

/** 33 điểm dáng, mỗi điểm 3 số: x, y chuẩn hóa 0..1 và visibility. */
@Serializable
class BodyData(val landmarks: FloatArray) {
    init {
        require(landmarks.size == PoseMesh.COUNT * 3) { "expected ${PoseMesh.COUNT * 3} floats" }
    }

    fun point(i: Int, w: Int, h: Int): Vec2 = Vec2(landmarks[3 * i] * w, landmarks[3 * i + 1] * h)

    fun visible(i: Int): Boolean = landmarks[3 * i + 2] >= PoseMesh.VISIBLE_MIN

    /** Trung điểm hông (chuẩn hóa); hông không thấy thì trung điểm vai; không có thì trung bình các điểm thấy được. */
    val centerX: Float
        get() {
            val l = PoseMesh.L_HIP
            val r = PoseMesh.R_HIP
            if (visible(l) && visible(r)) return (landmarks[3 * l] + landmarks[3 * r]) / 2f
            val sl = PoseMesh.L_SHOULDER
            val sr = PoseMesh.R_SHOULDER
            if (visible(sl) && visible(sr)) return (landmarks[3 * sl] + landmarks[3 * sr]) / 2f
            var sum = 0f
            var n = 0
            for (i in 0 until PoseMesh.COUNT) if (visible(i)) {
                sum += landmarks[3 * i]
                n++
            }
            return if (n == 0) 0.5f else sum / n
        }

    override fun equals(other: Any?): Boolean =
        this === other || (other is BodyData && landmarks.contentEquals(other.landmarks))

    override fun hashCode(): Int = landmarks.contentHashCode()
}

fun List<BodyData>.sortedLeftToRight(): List<BodyData> = sortedBy { it.centerX }
