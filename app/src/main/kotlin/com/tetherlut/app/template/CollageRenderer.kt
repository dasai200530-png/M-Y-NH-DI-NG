package com.tetherlut.app.template

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.tetherlut.app.logo.LogoPainter
import com.tetherlut.app.media.ExportNaming
import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.store.LogoSettings
import com.tetherlut.edit.template.CollageLayout
import com.tetherlut.edit.template.Template
import com.tetherlut.edit.template.TemplateCell
import com.tetherlut.edit.template.TemplateShape
import com.tetherlut.edit.template.TemplateText
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Phần tính toán thuần (không Android) của bộ dựng ảnh ghép và của việc lưu. */
object CollageRendererLogic {
    const val EMPTY_SLOT_MESSAGE = "Còn ô chưa có ảnh"
    private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")

    /** Chiều cao ảnh ra theo tỉ lệ của mẫu. */
    fun outHeight(t: Template, outW: Int): Int = (outW.toDouble() * t.height / t.width).roundToInt().coerceAtLeast(1)

    /**
     * Cạnh dài ước lượng của ảnh trong một ô khi chưa biết cỡ ảnh thật: `ceil(max(cellW, cellH) · zoom)` (zoom kẹp 1..5).
     * Chỉ là dự phòng; có cỡ ảnh thật thì dùng [neededLongEdge].
     */
    fun cellLongEdge(cell: TemplateCell, outW: Int, outH: Int, zoom: Float): Int {
        val side = max(cell.w * outW, cell.h * outH)
        return ceil(side * zoom.coerceIn(1f, CollageLayout.MAX_ZOOM)).toInt().coerceAtLeast(1)
    }

    /**
     * Cạnh dài cần của ảnh cỡ [imgW]×[imgH] để lấp (cover) ô [cellW]×[cellH] điểm ảnh ở zoom [zoom] (kẹp 1..5) mà vẫn sắc:
     * `ceil(max(cellW/imgW, cellH/imgH) · zoom · max(imgW, imgH))`, không vượt quá cạnh dài của ảnh gốc.
     */
    fun neededLongEdge(cellW: Double, cellH: Double, imgW: Int, imgH: Int, zoom: Float): Int {
        val long = max(imgW, imgH).coerceAtLeast(1)
        val cover = max(cellW / imgW.coerceAtLeast(1), cellH / imgH.coerceAtLeast(1))
        // Trừ một chút trước khi làm tròn lên: tỉ lệ ô là Float (0.8f = 0.80000001...) không được đẩy cạnh lên thêm 1 điểm.
        return ceil(cover * zoom.coerceIn(1f, CollageLayout.MAX_ZOOM) * long - 1e-3).toInt().coerceIn(1, long)
    }

    /**
     * Chiều rộng ảnh ra sau khi kẹp ngân sách: ảnh ra không quá nửa [maxPixels] điểm ảnh (nửa còn lại dành cho ảnh trong
     * ô). Giữ tỉ lệ của mẫu.
     */
    fun fitOutWidth(t: Template, outW: Int, maxPixels: Long): Int {
        val maxOut = maxPixels / 2
        if (outW.toLong() * outHeight(t, outW) <= maxOut) return outW
        var w = floor(sqrt(maxOut.toDouble() * t.width / t.height)).toInt().coerceIn(1, outW)
        while (w > 1 && w.toLong() * outHeight(t, w) > maxOut) w--
        return w
    }

    /** Kẹp cạnh dài [edge] để bitmap ảnh trong ô (cỡ [size] nếu biết, ngược lại coi là vuông) không quá [pixels] điểm ảnh. */
    fun clampEdgeToPixels(edge: Int, size: Pair<Int, Int>?, pixels: Long): Int {
        val aspect = if (size == null) {
            1.0
        } else {
            val long = max(size.first, size.second).coerceAtLeast(1).toDouble()
            size.first.coerceAtLeast(1) * size.second.coerceAtLeast(1) / (long * long)
        }
        val maxEdge = floor(sqrt(pixels.coerceAtLeast(1).toDouble() / aspect)).toInt()
        return min(edge, maxEdge).coerceAtLeast(1)
    }

    /**
     * Cạnh dài cần cho mỗi ô số (slot); nhiều ô cùng số lấy ô lớn nhất, zoom lấy theo ảnh của ô số đó. [size] cho cỡ thật
     * (đã xoay) của ảnh theo mã ảnh, null = chưa biết (dùng [cellLongEdge]). [slotPixels] là ngân sách điểm ảnh của một
     * ảnh trong ô.
     */
    fun slotLongEdges(
        t: Template,
        c: Collage,
        outW: Int,
        size: (photoId: String) -> Pair<Int, Int>? = { null },
        slotPixels: Long = Long.MAX_VALUE,
    ): Map<Int, Int> {
        val outH = outHeight(t, outW)
        val out = LinkedHashMap<Int, Int>()
        for (cell in t.cells) {
            val s = c.slots[cell.slot]
            val zoom = s?.zoom ?: 1f
            val dims = s?.let { size(it.photoId) }
            val edge = if (dims == null) {
                cellLongEdge(cell, outW, outH, zoom)
            } else {
                neededLongEdge(cell.w.toDouble() * outW, cell.h.toDouble() * outH, dims.first, dims.second, zoom)
            }
            out[cell.slot] = max(out[cell.slot] ?: 0, edge)
        }
        if (slotPixels < Long.MAX_VALUE) {
            for ((slot, edge) in out.entries.toList()) {
                out[slot] = clampEdgeToPixels(edge, c.slots[slot]?.let { size(it.photoId) }, slotPixels)
            }
        }
        return out
    }

    /** Một bước vẽ: ô thứ [cellIndex] (số [slot]); dựng ảnh của slot ở bước [openSlot], thu hồi sau bước [releaseSlot]. */
    data class DrawStep(val cellIndex: Int, val slot: Int, val openSlot: Boolean, val releaseSlot: Boolean)

    /** Các bước vẽ theo đúng thứ tự danh sách ô của mẫu (ô sau nằm trên). */
    fun drawPlan(t: Template): List<DrawStep> {
        val first = HashMap<Int, Int>()
        val last = HashMap<Int, Int>()
        t.cells.forEachIndexed { i, cell ->
            first.putIfAbsent(cell.slot, i)
            last[cell.slot] = i
        }
        return t.cells.mapIndexed { i, cell -> DrawStep(i, cell.slot, first[cell.slot] == i, last[cell.slot] == i) }
    }

    /** Số slot có ảnh sống cùng lúc lớn nhất khi vẽ theo [drawPlan]. */
    fun maxOpenSlots(t: Template): Int {
        var open = 0
        var max = 0
        for (step in drawPlan(t)) {
            if (step.openSlot) open++
            max = max(max, open)
            if (step.releaseSlot) open--
        }
        return max.coerceAtLeast(1)
    }

    /** Các ô số của mẫu chưa có trong [filled], tăng dần. */
    fun missingSlots(t: Template, filled: Set<Int>): List<Int> = t.cells.map { it.slot }.distinct().filter { it !in filled }.sorted()

    fun requireFilled(t: Template, filled: Set<Int>) {
        if (missingSlots(t, filled).isNotEmpty()) throw IllegalStateException(EMPTY_SLOT_MESSAGE)
    }

    /**
     * Khóa nội dung ảnh ghép: mẫu ([templateFingerprint]), ảnh/zoom/dịch từng ô kèm khóa render của ảnh đó
     * ([slotKeys] theo số ô, null = ảnh không còn), chữ và logo. Đổi bất kỳ thứ gì ở trên thì khóa đổi.
     */
    fun key(c: Collage, templateFingerprint: String, slotKeys: Map<Int, String?>, logoKey: String?): String {
        val sb = StringBuilder("collage2|").append(c.templateId).append('|').append(templateFingerprint)
        c.slots.toSortedMap().forEach { (i, s) ->
            sb.append("|$i:${s.photoId},${s.zoom},${s.panX},${s.panY},${slotKeys[i] ?: "-"}")
        }
        c.texts.toSortedMap().forEach { (k, v) -> sb.append("|t:$k=$v") }
        if (logoKey != null) sb.append("|logo:").append(logoKey)
        return MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
    }

    /** `"<tên Buổi>_ghep_<yyyyMMdd_HHmmss>.jpg"`; tên Buổi bỏ ký tự cấm, rỗng thì thành "TetherLUT". */
    fun fileName(sessionName: String, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val name = ExportNaming.cleanName(sessionName).ifEmpty { "TetherLUT" }
        return "${name}_ghep_${STAMP.format(Instant.ofEpochMilli(nowMs).atZone(zone))}.jpg"
    }
}

/** Dựng ảnh ghép bằng [Canvas]. Không giữ trạng thái; ảnh trong ô do người gọi cấp (đã dựng qua đường xuất). */
object CollageRenderer {
    private const val PLACEHOLDER_FILL = "#DDDDDD"
    private const val PLACEHOLDER_PLUS = "#888888"
    private const val MIN_TEXT_PX = 4f

    /**
     * Cỡ ảnh ra `w × round(w·height/width)` với `w ≤ outW` (thu nhỏ khi vượt [maxPixels], xem
     * [CollageRendererLogic.fitOutWidth]). [photo] trả ảnh của ô (cạnh dài ≈ tham số thứ hai), null = ảnh đã bị xóa → ô
     * trống. Ô trống: [placeholders] → nền xám có dấu "+", ngược lại ném `IllegalStateException`. [photoSize] cho cỡ thật
     * (đã xoay) của ảnh để tính cạnh dài cần; null = ước lượng theo ô. Các ô vẽ đúng thứ tự danh sách ô của mẫu (ô sau nằm
     * trên). Ảnh của mỗi ô số dựng một lần ở ô đầu tiên của số đó và thu hồi sau ô cuối cùng; ngân sách điểm ảnh của ảnh
     * trong ô chia đều cho số ô số sống cùng lúc lớn nhất ([CollageRendererLogic.maxOpenSlots]).
     */
    suspend fun render(
        t: Template,
        c: Collage,
        outW: Int,
        sessionName: String,
        dateMs: Long,
        photo: suspend (photoId: String, longEdge: Int) -> Bitmap?,
        image: (String) -> Bitmap?,
        logo: Pair<Bitmap, LogoSettings>?,
        placeholders: Boolean,
        photoSize: suspend (photoId: String) -> Pair<Int, Int>? = { null },
        maxPixels: Long = Long.MAX_VALUE,
    ): Bitmap {
        if (!placeholders) CollageRendererLogic.requireFilled(t, c.slots.keys)
        val w = CollageRendererLogic.fitOutWidth(t, outW, maxPixels)
        val h = CollageRendererLogic.outHeight(t, w)
        val sizes = HashMap<String, Pair<Int, Int>?>()
        for (s in c.slots.values) if (s.photoId !in sizes) sizes[s.photoId] = photoSize(s.photoId)
        val slotPixels = if (maxPixels == Long.MAX_VALUE) Long.MAX_VALUE else (maxPixels - w.toLong() * h).coerceAtLeast(1)
        val open = CollageRendererLogic.maxOpenSlots(t)
        val perSlotPixels = if (slotPixels == Long.MAX_VALUE) slotPixels else (slotPixels / open).coerceAtLeast(1)
        val edges = CollageRendererLogic.slotLongEdges(t, c, w, { sizes[it] }, perSlotPixels)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val live = HashMap<Int, Bitmap?>()
        try {
            val canvas = Canvas(out)
            drawBase(canvas, t, w, h, image)
            for (step in CollageRendererLogic.drawPlan(t)) {
                if (step.openSlot) {
                    val s = c.slots[step.slot]
                    live[step.slot] = s?.let { photo(it.photoId, edges.getValue(step.slot)) }
                }
                val bmp = live[step.slot]
                if (bmp == null && !placeholders) throw IllegalStateException(CollageRendererLogic.EMPTY_SLOT_MESSAGE)
                drawCell(canvas, t.cells[step.cellIndex], c, w, h, bmp)
                if (step.releaseSlot) {
                    live.remove(step.slot)?.let { if (!it.isRecycled) it.recycle() }
                }
            }
            drawTop(canvas, t, c, w, h, sessionName, dateMs, image)
            if (logo != null) LogoPainter.draw(out, logo.first, logo.second)
            return out
        } catch (e: Throwable) {
            out.recycle()
            throw e
        } finally {
            for (b in live.values) if (b != null && !b.isRecycled) b.recycle()
        }
    }

    private fun drawBase(canvas: Canvas, t: Template, w: Int, h: Int, image: (String) -> Bitmap?) {
        // Nền trong suốt (#AARRGGBB) vẫn phải ra ảnh JPEG đục: trải trắng trước.
        canvas.drawColor(Color.WHITE)
        canvas.drawColor(Color.parseColor(t.background))
        t.backgroundImage?.let { name ->
            image(name)?.let { bg -> drawCover(canvas, bg, RectF(0f, 0f, w.toFloat(), h.toFloat())) }
        }
        t.shapes.filter { !it.above }.forEach { drawShape(canvas, it, w, h) }
    }

    private fun drawTop(
        canvas: Canvas,
        t: Template,
        c: Collage,
        w: Int,
        h: Int,
        sessionName: String,
        dateMs: Long,
        image: (String) -> Bitmap?,
    ) {
        for (o in t.overlays) {
            val bmp = image(o.image) ?: continue
            canvas.drawBitmap(bmp, null, RectF(o.x * w, o.y * h, (o.x + o.w) * w, (o.y + o.h) * h), bitmapPaint())
        }
        t.shapes.filter { it.above }.forEach { drawShape(canvas, it, w, h) }
        for (tx in t.texts) drawText(canvas, tx, c.texts[tx.id] ?: tx.text, w, h, sessionName, dateMs)
    }

    private fun bitmapPaint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    private fun drawCover(canvas: Canvas, bmp: Bitmap, rect: RectF) {
        if (bmp.width <= 0 || bmp.height <= 0) return
        val p = CollageLayout.placement(rect.width(), rect.height(), bmp.width.toFloat(), bmp.height.toFloat(), 1f, 0f, 0f)
        canvas.save()
        canvas.clipRect(rect)
        val m = Matrix().apply {
            postScale(p.scale, p.scale)
            postTranslate(rect.left + p.dx, rect.top + p.dy)
        }
        canvas.drawBitmap(bmp, m, bitmapPaint())
        canvas.restore()
    }

    private fun drawCell(canvas: Canvas, cell: TemplateCell, c: Collage, w: Int, h: Int, bmp: Bitmap?) {
        val r = CollageLayout.cellRect(cell, w, h)
        val rect = RectF(r.x, r.y, r.x + r.w, r.y + r.h)
        val radius = cell.radius * min(r.w, r.h)
        canvas.save()
        try {
            if (cell.rotation != 0f) canvas.rotate(cell.rotation, rect.centerX(), rect.centerY())
            val clip = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
            canvas.clipPath(clip)
            if (bmp == null || bmp.width <= 0 || bmp.height <= 0) {
                canvas.drawPath(clip, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(PLACEHOLDER_FILL) })
                drawPlus(canvas, rect)
                return
            }
            val s = c.slots[cell.slot]
            val p = CollageLayout.placement(
                r.w, r.h, bmp.width.toFloat(), bmp.height.toFloat(), s?.zoom ?: 1f, s?.panX ?: 0f, s?.panY ?: 0f,
            )
            val m = Matrix().apply {
                postScale(p.scale, p.scale)
                postTranslate(rect.left + p.dx, rect.top + p.dy)
            }
            canvas.drawBitmap(bmp, m, bitmapPaint())
        } finally {
            canvas.restore()
        }
    }

    private fun drawPlus(canvas: Canvas, rect: RectF) {
        val half = min(rect.width(), rect.height()) * 0.12f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(PLACEHOLDER_PLUS)
            style = Paint.Style.STROKE
            strokeWidth = max(2f, min(rect.width(), rect.height()) * 0.03f)
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(rect.centerX() - half, rect.centerY(), rect.centerX() + half, rect.centerY(), paint)
        canvas.drawLine(rect.centerX(), rect.centerY() - half, rect.centerX(), rect.centerY() + half, paint)
    }

    private fun drawShape(canvas: Canvas, s: TemplateShape, w: Int, h: Int) {
        val rect = RectF(s.x * w, s.y * h, (s.x + s.w) * w, (s.y + s.h) * h)
        val stroke = s.stroke * h
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(s.color)
            if (s.type == "line" || s.stroke > 0f) {
                style = Paint.Style.STROKE
                strokeWidth = max(1f, stroke)
            } else {
                style = Paint.Style.FILL
            }
        }
        when (s.type) {
            "oval" -> canvas.drawOval(rect, paint)
            // Đường thẳng nằm ngang nếu khung rộng hơn cao, ngược lại thẳng đứng, ở giữa khung.
            "line" -> if (rect.width() >= rect.height()) {
                canvas.drawLine(rect.left, rect.centerY(), rect.right, rect.centerY(), paint)
            } else {
                canvas.drawLine(rect.centerX(), rect.top, rect.centerX(), rect.bottom, paint)
            }
            else -> {
                val rad = s.radius * min(rect.width(), rect.height())
                if (rad > 0f) canvas.drawRoundRect(rect, rad, rad, paint) else canvas.drawRect(rect, paint)
            }
        }
    }

    private fun typefaceFor(font: String, bold: Boolean, italic: Boolean): Typeface {
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return when (font) {
            "serif" -> Typeface.create(Typeface.SERIF, style)
            "mono" -> Typeface.create(Typeface.MONOSPACE, style)
            "script" -> {
                val cursive = Typeface.create("cursive", style)
                // Máy không có phông chữ viết tay thì Android trả phông mặc định: dùng serif nghiêng.
                if (cursive == Typeface.create(Typeface.DEFAULT, style)) {
                    Typeface.create(Typeface.SERIF, if (bold) Typeface.BOLD_ITALIC else Typeface.ITALIC)
                } else {
                    cursive
                }
            }
            else -> Typeface.create(Typeface.SANS_SERIF, style)
        }
    }

    private fun drawText(canvas: Canvas, tx: TemplateText, raw: String, w: Int, h: Int, sessionName: String, dateMs: Long) {
        val text = TemplateText.resolve(raw, sessionName, dateMs)
        if (text.isEmpty()) return
        val boxW = (tx.w * w).roundToInt().coerceAtLeast(1)
        val boxH = tx.h * h
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(tx.color)
            typeface = typefaceFor(tx.font, tx.bold, tx.italic)
            textSize = tx.size * h
        }
        val align = when (tx.align) {
            "left" -> Layout.Alignment.ALIGN_NORMAL
            "right" -> Layout.Alignment.ALIGN_OPPOSITE
            else -> Layout.Alignment.ALIGN_CENTER
        }
        fun layout() = StaticLayout.Builder.obtain(text, 0, text.length, paint, boxW).setAlignment(align).build()
        var l = layout()
        // Tự thu cỡ chữ đến khi vừa chiều cao khung.
        while (l.height > boxH && paint.textSize > MIN_TEXT_PX) {
            paint.textSize = max(MIN_TEXT_PX, paint.textSize * 0.92f)
            l = layout()
        }
        canvas.save()
        canvas.translate(tx.x * w, tx.y * h + max(0f, (boxH - l.height) / 2f))
        l.draw(canvas)
        canvas.restore()
    }
}
