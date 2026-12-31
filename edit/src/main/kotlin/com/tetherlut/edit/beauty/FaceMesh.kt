package com.tetherlut.edit.beauty

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.Serializable

data class Vec2(val x: Float, val y: Float) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(k: Float) = Vec2(x * k, y * k)
    operator fun unaryMinus() = Vec2(-x, -y)
    fun dot(o: Vec2): Float = x * o.x + y * o.y
    fun length(): Float = hypot(x, y)
}

/** MediaPipe landmark indices (478 points). */
object FaceMesh {
    const val COUNT = 478
    val OVAL = intArrayOf(
        10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288, 397, 365, 379, 378, 400, 377, 152, 148,
        176, 149, 150, 136, 172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109,
    )
    val RIGHT_EYE = intArrayOf(33, 246, 161, 160, 159, 158, 157, 173, 133, 155, 154, 153, 145, 144, 163, 7)
    val LEFT_EYE = intArrayOf(263, 466, 388, 387, 386, 385, 384, 398, 362, 382, 381, 380, 374, 373, 390, 249)
    val RIGHT_BROW = intArrayOf(46, 53, 52, 65, 55, 70, 63, 105, 66, 107)
    val LEFT_BROW = intArrayOf(276, 283, 282, 295, 285, 300, 293, 334, 296, 336)
    val LIPS_OUTER = intArrayOf(
        61, 185, 40, 39, 37, 0, 267, 269, 270, 409, 291, 375, 321, 405, 314, 17, 84, 181, 91, 146,
    )
    /** Viền trong của môi (miệng mở thấy răng). */
    val LIPS_INNER = intArrayOf(
        78, 191, 80, 81, 82, 13, 312, 311, 310, 415, 308, 324, 318, 402, 317, 14, 87, 178, 88, 95,
    )
    const val IRIS_R = 468
    const val IRIS_L = 473
    const val EYE_CORNER_R_OUTER = 33
    const val EYE_CORNER_R_INNER = 133
    const val EYE_CORNER_L_OUTER = 263
    const val EYE_CORNER_L_INNER = 362
    const val NOSE_WING_R = 48
    const val NOSE_WING_L = 278
    const val NOSE_TIP = 4
    const val AXIS_TOP = 168
    const val CHIN = 152
    val JAW_R = intArrayOf(172, 136, 150)
    val JAW_L = intArrayOf(397, 365, 379)
    const val NEAR_CHIN_R = 149
    const val NEAR_CHIN_L = 378
    const val FACE_EDGE_R = 234
    const val FACE_EDGE_L = 454

    /** Below this [FaceData.yawRatio] the face is turned (yaw): no warp ops for it. */
    const val FRONTAL_MIN_RATIO = 0.4f
}

/** 478 landmarks, x,y normalized 0..1, interleaved. */
@Serializable
class FaceData(val landmarks: FloatArray) {
    init {
        require(landmarks.size == FaceMesh.COUNT * 2) { "expected ${FaceMesh.COUNT * 2} floats" }
    }

    fun point(i: Int, w: Int, h: Int): Vec2 = Vec2(landmarks[2 * i] * w, landmarks[2 * i + 1] * h)

    fun widthPx(w: Int, h: Int): Float =
        (point(FaceMesh.FACE_EDGE_R, w, h) - point(FaceMesh.FACE_EDGE_L, w, h)).length()

    /**
     * Pose check in pixels of a w x h image: min / max of the distances from the nose tip (4) to the face edges
     * (234, 454); 1 for a frontal face, small when the head is turned to one side.
     */
    fun yawRatio(w: Int, h: Int): Float {
        val nose = point(FaceMesh.NOSE_TIP, w, h)
        val a = (point(FaceMesh.FACE_EDGE_R, w, h) - nose).length()
        val b = (point(FaceMesh.FACE_EDGE_L, w, h) - nose).length()
        val hi = max(a, b)
        return if (hi <= 0f) 0f else min(a, b) / hi
    }

    /** False when the face is turned ([yawRatio] < [FaceMesh.FRONTAL_MIN_RATIO]): it gets no warp. */
    fun isFrontal(w: Int, h: Int): Boolean = yawRatio(w, h) >= FaceMesh.FRONTAL_MIN_RATIO

    val centerX: Float
        get() = FaceMesh.OVAL.sumOf { landmarks[2 * it].toDouble() }.toFloat() / FaceMesh.OVAL.size

    override fun equals(other: Any?): Boolean =
        this === other || (other is FaceData && landmarks.contentEquals(other.landmarks))

    override fun hashCode(): Int = landmarks.contentHashCode()
}

fun List<FaceData>.sortedLeftToRight(): List<FaceData> = sortedBy { it.centerX }
