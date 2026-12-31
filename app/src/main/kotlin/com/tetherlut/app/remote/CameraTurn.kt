package com.tetherlut.app.remote

import android.view.OrientationEventListener
import android.view.Surface
import kotlin.math.abs

/** Hướng cầm máy, tính bằng cảm biến nên đúng cả khi người dùng khóa xoay màn hình. */
object CameraTurn {
    /**
     * `Surface.ROTATION_x` mới từ góc nghiêng [degrees] (0..359) của cảm biến. Chỉ đổi khi máy đã nghiêng hẳn sang hướng
     * khác, để đứng chéo 45° không bị nhảy qua lại.
     */
    fun next(current: Int, degrees: Int): Int {
        if (degrees == OrientationEventListener.ORIENTATION_UNKNOWN) return current
        val held = when (current) {
            Surface.ROTATION_90 -> 270
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 90
            else -> 0
        }
        val off = abs(degrees - held).let { minOf(it, 360 - it) }
        if (off < 60) return current
        return when (degrees) {
            in 45 until 135 -> Surface.ROTATION_270
            in 135 until 225 -> Surface.ROTATION_180
            in 225 until 315 -> Surface.ROTATION_90
            else -> Surface.ROTATION_0
        }
    }

    /** Điểm (0..1) trên khung hình đứng thẳng → điểm trên khung gốc của cảm biến, khung gốc phải xoay [degrees] theo kim đồng hồ mới thẳng. */
    fun toSensor(x: Float, y: Float, degrees: Int): Pair<Float, Float> = when (degrees) {
        90 -> y to 1 - x
        180 -> 1 - x to 1 - y
        270 -> 1 - y to x
        else -> x to y
    }
}
