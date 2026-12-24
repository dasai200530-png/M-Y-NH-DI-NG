package com.tetherlut.app.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader

/** Ảnh người vẽ giả (không phải ảnh thật) để xem khung, chữ có che mặt không. */
internal fun fakePortrait(w: Int, h: Int, seed: Int = 0): Bitmap {
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    val pal = listOf(
        0xFFFFB870.toInt() to 0xFF6A4B50.toInt(), 0xFF8FC7E8.toInt() to 0xFF3E6A57.toInt(),
        0xFFE8A0B8.toInt() to 0xFF5B4A7A.toInt(), 0xFFD9D2C4.toInt() to 0xFF6B7480.toInt(),
    )[seed % 4]
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), pal.first, pal.second, Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    val s = minOf(w.toFloat(), h * 9f / 16f)
    for (k in 0..6) {
        p.shader = RadialGradient(w * (0.1f + 0.14f * k), h * (0.2f + 0.07f * ((k * 3) % 5)), s * 0.09f, 0x66FFFFFF, 0, Shader.TileMode.CLAMP)
        c.drawCircle(w * (0.1f + 0.14f * k), h * (0.2f + 0.07f * ((k * 3) % 5)), s * 0.09f, p)
    }
    p.shader = null
    val x = w / 2f
    val y = h * 0.40f
    p.color = 0xFF2A1B18.toInt()
    c.drawOval(x - s * 0.17f, y - s * 0.21f, x + s * 0.17f, y + s * 0.3f, p)
    p.color = listOf(0xFFF7F3EA, 0xFFB5303A, 0xFF2D5E8C, 0xFFE8C35A)[seed % 4].toInt()
    c.drawRoundRect(x - s * 0.28f, y + s * 0.24f, x + s * 0.28f, h + s * 0.2f, s * 0.14f, s * 0.14f, p)
    p.color = 0xFFF0C3A0.toInt()
    c.drawRect(x - s * 0.05f, y + s * 0.1f, x + s * 0.05f, y + s * 0.28f, p)
    c.drawOval(x - s * 0.12f, y - s * 0.15f, x + s * 0.12f, y + s * 0.16f, p)
    p.color = 0xFF3A2420.toInt()
    c.drawCircle(x - s * 0.045f, y, s * 0.012f, p)
    c.drawCircle(x + s * 0.045f, y, s * 0.012f, p)
    return out
}
