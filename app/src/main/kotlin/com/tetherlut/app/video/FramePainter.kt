package com.tetherlut.app.video

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.tetherlut.edit.video.template.FrameStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Vẽ khung có sẵn lên nền trong suốt cỡ khung video. Mọi số đo tính theo khung 1080×1920 rồi co theo bề ngang. */
object FramePainter {
    private const val W = 1080f
    private const val H = 1920f

    fun draw(canvas: Canvas, style: FrameStyle) {
        if (style == FrameStyle.NONE) return
        canvas.save()
        canvas.scale(canvas.width / W, canvas.height / H)
        when (style) {
            FrameStyle.NONE -> Unit
            FrameStyle.WHITE -> white(canvas)
            FrameStyle.POLAROID -> polaroid(canvas, style)
            FrameStyle.FILM -> film(canvas)
            FrameStyle.CINEMA -> cinema(canvas)
            FrameStyle.GOLD -> gold(canvas)
            FrameStyle.VHS -> vhs(canvas)
            FrameStyle.TET -> tet(canvas)
            FrameStyle.NOEL -> noel(canvas)
            FrameStyle.PARTY -> party(canvas)
        }
        canvas.restore()
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** Tô cả khung hình trừ ô [hole]. */
    private fun mat(c: Canvas, hole: RectF, color: Int, radius: Float = 0f) {
        val p = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, W, H, Path.Direction.CW)
            addRoundRect(hole, radius, radius, Path.Direction.CW)
        }
        c.drawPath(p, fill(color))
    }

    private fun white(c: Canvas) {
        mat(c, RectF(44f, 44f, W - 44f, H - 44f), 0xFFFFFFFF.toInt())
        c.drawRect(68f, 68f, W - 68f, H - 68f, stroke(0xE6FFFFFF.toInt(), 3f))
    }

    private fun polaroid(c: Canvas, style: FrameStyle) {
        val w = style.window
        val hole = RectF(w.left * W, w.top * H, w.right * W, w.bottom * H)
        mat(c, hole, 0xFFF8F5EE.toInt())
        // Mép giấy hơi chìm quanh ảnh.
        c.drawRect(hole, stroke(0x38000000, 4f))
    }

    private fun film(c: Canvas) {
        val strip = 92f
        val black = fill(0xFF0A0A0A.toInt())
        c.drawRect(0f, 0f, strip, H, black)
        c.drawRect(W - strip, 0f, W, H, black)
        c.drawRect(0f, 0f, W, 26f, black)
        c.drawRect(0f, H - 26f, W, H, black)
        val hole = fill(0xFFE9E6DE.toInt())
        var y = 34f
        while (y < H) {
            for (x in floatArrayOf(22f, W - strip + 22f)) c.drawRoundRect(x, y, x + 48f, y + 62f, 12f, 12f, hole)
            y += 104f
        }
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFB347.toInt()
            textSize = 19f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.15f
        }
        for ((k, at) in floatArrayOf(300f, 940f, 1580f).withIndex()) {
            c.save()
            // Chữ in nằm trong khe giữa lỗ phim và ảnh.
            c.rotate(90f, strip - 18f, at)
            c.drawText("TETHER 400   ${12 + k}A", strip - 18f, at, ink)
            c.restore()
        }
    }

    private fun cinema(c: Canvas) {
        val black = fill(Color.BLACK)
        c.drawRect(0f, 0f, W, 236f, black)
        c.drawRect(0f, H - 236f, W, H, black)
        // Tối dần nhẹ ở hai mép để chữ và ảnh liền nhau.
        for ((from, to) in listOf(236f to 420f, H - 236f to H - 420f)) {
            val p = Paint().apply { shader = LinearGradient(0f, from, 0f, to, 0x80000000.toInt(), 0, Shader.TileMode.CLAMP) }
            c.drawRect(0f, minOf(from, to), W, maxOf(from, to), p)
        }
    }

    private fun goldShader() = LinearGradient(
        0f, 0f, W, H,
        intArrayOf(0xFFF7E3A1.toInt(), 0xFFC9973B.toInt(), 0xFFFFF1C1.toInt(), 0xFFB98530.toInt(), 0xFFF3D98B.toInt()),
        null, Shader.TileMode.CLAMP,
    )

    private fun gold(c: Canvas) {
        val gold = goldShader()
        fun line(w: Float) = stroke(Color.WHITE, w).apply { shader = gold }
        // Viền tối rất nhẹ bên ngoài để đường vàng nổi trên nền sáng.
        mat(c, RectF(40f, 40f, W - 40f, H - 40f), 0x59140C04)
        c.drawRect(40f, 40f, W - 40f, H - 40f, line(9f))
        val r = 92f
        val inner = Path().apply {
            moveTo(66f + r, 66f)
            lineTo(W - 66f - r, 66f)
            quadTo(W - 66f - r, 66f + r, W - 66f, 66f + r)
            lineTo(W - 66f, H - 66f - r)
            quadTo(W - 66f - r, H - 66f - r, W - 66f - r, H - 66f)
            lineTo(66f + r, H - 66f)
            quadTo(66f + r, H - 66f - r, 66f, H - 66f - r)
            lineTo(66f, 66f + r)
            quadTo(66f + r, 66f + r, 66f + r, 66f)
            close()
        }
        c.drawPath(inner, line(4f))
        val dot = fill(Color.WHITE).apply { shader = gold }
        for (x in floatArrayOf(92f, W - 92f)) for (y in floatArrayOf(92f, H - 92f)) {
            val d = Path().apply {
                moveTo(x, y - 24f)
                quadTo(x + 5f, y - 5f, x + 24f, y)
                quadTo(x + 5f, y + 5f, x, y + 24f)
                quadTo(x - 5f, y + 5f, x - 24f, y)
                quadTo(x - 5f, y - 5f, x, y - 24f)
                close()
            }
            c.drawPath(d, dot)
        }
    }

    private fun vhs(c: Canvas) {
        val scan = fill(0x24000000)
        var y = 0f
        while (y < H) {
            c.drawRect(0f, y, W, y + 3f, scan)
            y += 8f
        }
        c.drawRect(0f, 0f, W, H, Paint().apply {
            shader = RadialGradient(W / 2, H / 2, H * 0.62f, intArrayOf(0, 0, 0x8C000000.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        })
        // Vệt nhiễu gần đáy như băng cũ.
        val rnd = Random(6)
        repeat(46) {
            val x = rnd.nextFloat() * W
            val ry = 1706f + rnd.nextFloat() * 40f
            c.drawRect(x, ry, x + 30f + rnd.nextFloat() * 160f, ry + 3f, fill(if (it % 3 == 0) 0x59FF4FA0 else 0x66FFFFFF))
        }
        fun osd(text: String, x: Float, ty: Float, align: Paint.Align) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 58f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textAlign = align
            }
            c.drawText(text, x - 4f, ty, Paint(p).apply { color = 0xA0FF2D6F.toInt() })
            c.drawText(text, x + 4f, ty, Paint(p).apply { color = 0xA02DE2FF.toInt() })
            c.drawText(text, x, ty, p.apply { color = 0xFFF4F4F4.toInt() })
        }
        osd("PLAY", 84f, 168f, Paint.Align.LEFT)
        val tri = Path().apply {
            moveTo(250f, 126f)
            lineTo(250f, 170f)
            lineTo(288f, 148f)
            close()
        }
        c.drawPath(tri, fill(0xFFF4F4F4.toInt()))
        osd("SP", W - 84f, 168f, Paint.Align.RIGHT)
        osd("STEREO", W - 84f, H - 110f, Paint.Align.RIGHT)
    }

    private fun petals(c: Canvas, x: Float, y: Float, r: Float, color: Int, edge: Int, turn: Float) {
        val p = fill(color)
        val e = stroke(edge, r * 0.06f)
        for (k in 0 until 5) {
            val a = turn + k * 2 * PI.toFloat() / 5
            val px = x + cos(a) * r * 0.56f
            val py = y + sin(a) * r * 0.56f
            c.drawCircle(px, py, r * 0.47f, p)
            c.drawCircle(px, py, r * 0.47f, e)
        }
        c.drawCircle(x, y, r * 0.3f, p)
        for (k in 0 until 7) {
            val a = turn + 0.3f + k * 2 * PI.toFloat() / 7
            val ex = x + cos(a) * r * 0.36f
            val ey = y + sin(a) * r * 0.36f
            c.drawLine(x, y, ex, ey, stroke(0xFFD98A2B.toInt(), r * 0.05f))
            c.drawCircle(ex, ey, r * 0.065f, fill(0xFFFFE08A.toInt()))
        }
    }

    private fun lantern(c: Canvas, x: Float, top: Float, r: Float) {
        val gold = 0xFFF2C14E.toInt()
        c.drawLine(x, 0f, x, top, stroke(gold, 5f))
        val body = RectF(x - r, top + r * 0.18f, x + r, top + r * 1.78f)
        c.drawOval(body, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(x - r * 0.25f, body.centerY() - r * 0.2f, r * 1.15f, 0xFFFF5A3C.toInt(), 0xFFB80F1A.toInt(), Shader.TileMode.CLAMP)
        })
        for (k in floatArrayOf(0.35f, 0.72f)) c.drawOval(RectF(x - r * k, body.top, x + r * k, body.bottom), stroke(0x99F2C14E.toInt(), 4f))
        val cap = fill(gold)
        c.drawRoundRect(x - r * 0.42f, top, x + r * 0.42f, top + r * 0.26f, 8f, 8f, cap)
        c.drawRoundRect(x - r * 0.42f, body.bottom - r * 0.08f, x + r * 0.42f, body.bottom + r * 0.18f, 8f, 8f, cap)
        for (k in -2..2) c.drawLine(x + k * r * 0.13f, body.bottom + r * 0.16f, x + k * r * 0.16f, body.bottom + r * 0.95f, stroke(gold, 5f))
    }

    private fun tet(c: Canvas) {
        c.drawRect(26f, 26f, W - 26f, H - 26f, stroke(0xFFC4161C.toInt(), 16f))
        c.drawRect(44f, 44f, W - 44f, H - 44f, stroke(0xFFF2C14E.toInt(), 5f))
        val wood = 0xFF5B3524.toInt()
        val pink = 0xFFFF9DB8.toInt()
        val deep = 0xFFE2577F.toInt()
        fun branch(vararg pts: Float) {
            val p = Path().apply {
                moveTo(pts[0], pts[1])
                var i = 2
                while (i < pts.size) {
                    quadTo(pts[i], pts[i + 1], pts[i + 2], pts[i + 3])
                    i += 4
                }
            }
            c.drawPath(p, stroke(wood, 15f))
        }
        // Cành đào góc trên trái và góc dưới phải.
        branch(0f, 330f, 120f, 250f, 210f, 130f, 260f, 70f, 420f, 66f)
        branch(150f, 220f, 260f, 210f, 330f, 170f)
        branch(W, H - 330f, W - 130f, H - 250f, W - 220f, H - 130f, W - 270f, H - 70f, W - 430f, H - 66f)
        branch(W - 160f, H - 220f, W - 270f, H - 210f, W - 340f, H - 170f)
        val blossoms = listOf(
            Triple(70f, 262f, 62f), Triple(188f, 150f, 74f), Triple(330f, 78f, 58f), Triple(326f, 176f, 46f), Triple(430f, 62f, 38f), Triple(54f, 380f, 40f),
        )
        for ((i, b) in blossoms.withIndex()) {
            petals(c, b.first, b.second, b.third, pink, deep, i * 0.7f)
            petals(c, W - b.first, H - b.second, b.third, pink, deep, i * 0.9f + 0.4f)
        }
        lantern(c, W - 150f, 96f, 74f)
        lantern(c, W - 330f, 44f, 54f)
        val rnd = Random(3)
        repeat(16) {
            val x = 60f + rnd.nextFloat() * (W - 120f)
            val y = if (it % 2 == 0) 430f + rnd.nextFloat() * 260f else H - 700f + rnd.nextFloat() * 300f
            if (x in 260f..820f) return@repeat
            c.save()
            c.rotate(rnd.nextFloat() * 360, x, y)
            c.drawOval(x - 15f, y - 9f, x + 15f, y + 9f, fill(0xE6FFB3C7.toInt()))
            c.restore()
        }
    }

    private fun snowflake(c: Canvas, x: Float, y: Float, r: Float, alpha: Int) {
        val p = stroke(Color.WHITE, r * 0.13f).apply { this.alpha = alpha }
        for (k in 0 until 6) {
            c.save()
            c.rotate(k * 60f, x, y)
            c.drawLine(x, y, x, y - r, p)
            c.drawLine(x, y - r * 0.6f, x - r * 0.26f, y - r * 0.86f, p)
            c.drawLine(x, y - r * 0.6f, x + r * 0.26f, y - r * 0.86f, p)
            c.restore()
        }
    }

    private fun noel(c: Canvas) {
        val rnd = Random(12)
        // Vòng thông vắt ngang phía trên, hai nhịp.
        val line = ArrayList<Pair<Float, Float>>()
        for (k in 0..160) {
            val x = k * W / 160
            line.add(x to 66f + 74f * sin(PI.toFloat() * ((x / (W / 2)) % 1f)))
        }
        for (pass in 0..2) for ((x, y) in line) repeat(3) {
            val a = rnd.nextFloat() * 2 * PI.toFloat()
            val len = 34f + rnd.nextFloat() * 26f
            val g = intArrayOf(0xFF1C5B34.toInt(), 0xFF2A7A45.toInt(), 0xFF3C9457.toInt())[pass]
            c.drawLine(x, y, x + cos(a) * len, y + sin(a) * len * 0.8f, stroke(g, 6f))
        }
        val balls = intArrayOf(0xFFD6232F.toInt(), 0xFFF2C14E.toInt(), 0xFFEDEDED.toInt())
        for ((i, k) in intArrayOf(8, 28, 50, 72, 92, 112, 134, 154).withIndex()) {
            val (x, y) = line[k]
            val r = 30f + (i % 3) * 5f
            c.drawLine(x, y, x, y + 44f, stroke(0xFFF2C14E.toInt(), 4f))
            val cy = y + 44f + r
            c.drawCircle(x, cy, r, fill(balls[i % 3]))
            c.drawCircle(x - r * 0.35f, cy - r * 0.35f, r * 0.24f, fill(0xB3FFFFFF.toInt()))
            c.drawRect(x - 8f, y + 36f, x + 8f, y + 48f, fill(0xFFC99A2E.toInt()))
        }
        for (k in 4..156 step 11) {
            val (x, y) = line[k]
            c.drawCircle(x, y + 12f, 20f, fill(0x40FFE9A8))
            c.drawCircle(x, y + 12f, 8f, fill(0xFFFFF3C9.toInt()))
        }
        // Tuyết rơi hai bên, chừa giữa cho mặt người.
        repeat(34) {
            val side = 24f + rnd.nextFloat() * 190f
            val x = if (it % 2 == 0) side else W - side
            snowflake(c, x, 330f + rnd.nextFloat() * 1300f, 14f + rnd.nextFloat() * 26f, 130 + rnd.nextInt(110))
        }
        fun drift(height: Float, bump: Float, shift: Float, color: Int) {
            val p = Path().apply {
                moveTo(0f, H)
                lineTo(0f, H - height)
                for (k in 0..54) {
                    val x = k * 20f
                    lineTo(x, H - height - bump * sin(x / W * 2 * PI.toFloat() * 1.3f + shift))
                }
                lineTo(W, H)
                close()
            }
            c.drawPath(p, fill(color))
        }
        drift(104f, 34f, 0.6f, 0xFFD5E6F5.toInt())
        drift(70f, 26f, 2.4f, 0xFFFFFFFF.toInt())
    }

    private fun balloon(c: Canvas, x: Float, y: Float, r: Float, color: Int, to: Float) {
        val s = Path().apply {
            moveTo(x, y + r * 1.25f)
            cubicTo(x - 40f, y + r * 2f, x + 40f, y + r * 2.6f, to, H)
        }
        c.drawPath(s, stroke(0xB3FFFFFF.toInt(), 4f))
        c.drawOval(x - r, y - r * 1.18f, x + r, y + r * 1.18f, fill(color))
        val knot = Path().apply {
            moveTo(x, y + r * 1.12f)
            lineTo(x - 14f, y + r * 1.32f)
            lineTo(x + 14f, y + r * 1.32f)
            close()
        }
        c.drawPath(knot, fill(color))
        c.save()
        c.rotate(-28f, x - r * 0.42f, y - r * 0.5f)
        c.drawOval(x - r * 0.56f, y - r * 0.78f, x - r * 0.28f, y - r * 0.22f, fill(0x80FFFFFF.toInt()))
        c.restore()
    }

    private fun party(c: Canvas) {
        val colors = intArrayOf(0xFFFF5D73.toInt(), 0xFFFFC145.toInt(), 0xFF4CC9F0.toInt(), 0xFF80ED99.toInt(), 0xFFB388FF.toInt())
        // Dây cờ tam giác.
        fun ropeY(x: Float) = 40f + 120f * sin(PI.toFloat() * x / W)
        val rope = Path().apply {
            moveTo(0f, ropeY(0f))
            for (k in 1..54) lineTo(k * 20f, ropeY(k * 20f))
        }
        val n = 9
        for (k in 0 until n) {
            val x0 = (k + 0.08f) * W / n
            val x1 = (k + 0.92f) * W / n
            val flag = Path().apply {
                moveTo(x0, ropeY(x0))
                lineTo(x1, ropeY(x1))
                lineTo((x0 + x1) / 2, ropeY((x0 + x1) / 2) + 124f)
                close()
            }
            c.drawPath(flag, fill(colors[k % colors.size]))
        }
        c.drawPath(rope, stroke(Color.WHITE, 7f))
        val rnd = Random(20)
        repeat(90) {
            val side = 14f + rnd.nextFloat() * rnd.nextFloat() * 330f
            val x = if (it % 2 == 0) side else W - side
            val y = 250f + rnd.nextFloat() * 1500f
            val p = fill(colors[rnd.nextInt(colors.size)])
            c.save()
            c.rotate(rnd.nextFloat() * 180, x, y)
            if (it % 3 == 0) c.drawCircle(x, y, 9f, p) else c.drawRoundRect(x - 13f, y - 6f, x + 13f, y + 6f, 3f, 3f, p)
            c.restore()
        }
        balloon(c, 96f, 1560f, 82f, colors[0], 130f)
        balloon(c, 190f, 1690f, 70f, colors[1], 150f)
        balloon(c, W - 96f, 1540f, 84f, colors[2], W - 130f)
        balloon(c, W - 196f, 1684f, 70f, colors[4], W - 150f)
    }
}
