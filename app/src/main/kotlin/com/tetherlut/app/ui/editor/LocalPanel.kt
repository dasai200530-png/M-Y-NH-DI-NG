package com.tetherlut.app.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixNormal
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.FormatPaint
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Tonality
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.tetherlut.edit.beauty.Vec2
import com.tetherlut.edit.effects.LocalKind
import com.tetherlut.edit.effects.LocalMask
import com.tetherlut.edit.effects.LocalMath
import com.tetherlut.edit.effects.LocalStroke
import com.tetherlut.edit.effects.StrokeMode
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val Accent = Color(0xFF3D8BFF)

/** Ghi các vùng chỉnh: kéo chỉ xem trước, thả tay ghi một lần. */
interface LocalEdits {
    fun addLocal(mask: LocalMask)
    fun dragLocal(index: Int, mask: LocalMask)
    fun commitLocal(index: Int, mask: LocalMask)
    fun removeLocal(index: Int)
}

/** Đang vẽ vùng tự vẽ: kiểu nét và cỡ cọ. Không lưu, thoát ra là hết. */
@Stable
class LocalDraw {
    var on by mutableStateOf(false)
    var mode by mutableStateOf(StrokeMode.PAINT)
    var size by mutableFloatStateOf(0.45f)

    fun start() {
        on = true
        mode = StrokeMode.PAINT
    }
}

private class LocalItem(
    val label: String,
    val icon: ImageVector,
    val range: ClosedFloatingPointRange<Float>,
    val get: (LocalMask) -> Float,
    /** Giá trị khi chưa chỉnh; khác thì icon có chấm. */
    val base: Float? = 0f,
    val shown: (LocalMask) -> Boolean = { true },
    val set: (LocalMask, Float) -> LocalMask,
)

private val FULL = -100f..100f
private val LOCAL_ITEMS = listOf(
    LocalItem("Phơi sáng", Icons.Filled.Exposure, FULL, { it.exposure }) { m, v -> m.copy(exposure = v) },
    LocalItem("Tương phản", Icons.Filled.Contrast, FULL, { it.contrast }) { m, v -> m.copy(contrast = v) },
    LocalItem("Bão hòa", Icons.Filled.Opacity, FULL, { it.saturation }) { m, v -> m.copy(saturation = v) },
    LocalItem("Nhiệt độ", Icons.Filled.Thermostat, FULL, { it.warmth }) { m, v -> m.copy(warmth = v) },
    LocalItem("Hồng, lục", Icons.Filled.Tonality, FULL, { it.tint }) { m, v -> m.copy(tint = v) },
    LocalItem("Phủ màu", Icons.Filled.FormatPaint, 0f..100f, { it.color }) { m, v -> m.copy(color = v) },
    LocalItem("Sắc phủ", Icons.Filled.Palette, 0f..360f, { it.colorHue }, null, { it.color != 0f }) { m, v -> m.copy(colorHue = v) },
    LocalItem("Đổi sắc", Icons.Filled.InvertColors, -180f..180f, { it.hue }) { m, v -> m.copy(hue = v) },
    LocalItem("Viền mềm", Icons.Filled.BlurOn, 0f..100f, { it.feather * 100f }, null, { it.kind != LocalKind.LINEAR }) { m, v -> m.copy(feather = v / 100f) },
    LocalItem("Xoay", Icons.AutoMirrored.Filled.RotateRight, -90f..90f, { it.angle }, shown = { it.kind.boxed }) { m, v -> m.copy(angle = v) },
)

private val PAINT = LOCAL_ITEMS.first { it.label == "Phủ màu" }

/** Sắc hay dùng để phủ một vùng: tên, độ sắc. */
private val TONES = listOf(
    "Đỏ" to 0f, "Cam nắng" to 28f, "Vàng" to 48f, "Lá" to 110f, "Ngọc" to 170f, "Trời" to 205f, "Lam" to 228f, "Tím" to 275f, "Hồng" to 330f,
)

/**
 * Lớp chồng trên ảnh xem trước khi chỉnh theo vùng: vẽ các vùng và nhận kéo tay cầm (một ngón). Kéo chỉ xem trước
 * ([onDrag]); thả tay ghi một lần ([onCommit]). Chạm chấm giữa của vùng khác là chọn vùng đó.
 */
@Composable
fun LocalOverlay(
    imageW: Int,
    imageH: Int,
    zoom: Float,
    panX: Float,
    panY: Float,
    masks: List<LocalMask>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    onDrag: (Int, LocalMask) -> Unit,
    onCommit: (Int, LocalMask) -> Unit,
) {
    val density = LocalDensity.current.density
    var view by remember { mutableStateOf(IntSize.Zero) }
    val curMasks by rememberUpdatedState(masks)
    val curSelected by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val drag by rememberUpdatedState(onDrag)
    val commit by rememberUpdatedState(onCommit)
    var live by remember { mutableStateOf<Pair<Int, LocalMask>?>(null) }
    fun transform() = ViewTransform(view.width, view.height, imageW, imageH, zoom, panX, panY)

    Canvas(
        Modifier
            .fillMaxSize()
            .onSizeChanged { view = it }
            .pointerInput(imageW, imageH) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (view.width == 0 || view.height == 0) return@awaitEachGesture
                    val t = transform()
                    val hit = LocalLogic.hit(t, curMasks, curSelected, down.position.x, down.position.y, 28f * density)
                        ?: return@awaitEachGesture
                    down.consume()
                    if (hit.index != curSelected) select(hit.index)
                    val start = curMasks.getOrNull(hit.index) ?: return@awaitEachGesture
                    var last: LocalMask? = null
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val c = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            if (c.positionChange() != Offset.Zero) {
                                val next = LocalLogic.drag(
                                    t, start, hit.handle, down.position.x, down.position.y, c.position.x, c.position.y,
                                )
                                last = next
                                live = hit.index to next
                                drag(hit.index, next)
                                c.consume()
                            }
                        }
                    } finally {
                        live = null
                        last?.let { commit(hit.index, it) }
                    }
                }
            },
    ) {
        if (view.width == 0 || view.height == 0) return@Canvas
        val t = transform()
        val thin = 1.5f * density
        val pin = 7f * density
        masks.forEachIndexed { i, stored ->
            val m = live?.takeIf { it.first == i }?.second ?: stored
            val sel = i == selected
            val color = if (sel) Accent else Color.White.copy(alpha = 0.75f)
            when (m.kind) {
                LocalKind.RADIAL, LocalKind.RECT, LocalKind.DIAMOND -> {
                    val c = LocalLogic.screen(t, m.ax, m.ay)
                    val rx = m.bx * imageW * t.scale
                    val ry = m.by * imageH * t.scale
                    val dash = PathEffect.dashPathEffect(floatArrayOf(8f * density, 6f * density))
                    rotate(m.angle, Offset(c.x, c.y)) {
                        shape(m.kind, color, c, rx, ry, Stroke(thin * if (sel) 1.5f else 1f))
                        val k = 1f - m.feather.coerceIn(0f, 1f)
                        if (sel && k > 0f) shape(m.kind, color.copy(alpha = 0.6f), c, rx * k, ry * k, Stroke(thin, pathEffect = dash))
                    }
                }
                LocalKind.DRAWN -> if (sel && !m.active) drawStrokes(t, m)
                LocalKind.LINEAR, LocalKind.BAND -> {
                    val b = LocalLogic.screen(t, m.bx, m.by)
                    val o = LocalLogic.screen(t, m.ax, m.ay)
                    // Vệt có hai mép đối xứng qua tâm.
                    val a = if (m.kind == LocalKind.BAND) Vec2(2 * o.x - b.x, 2 * o.y - b.y) else o
                    val dx = b.x - a.x
                    val dy = b.y - a.y
                    val len = max(1e-3f, hypot(dx, dy))
                    val long = hypot(view.width.toFloat(), view.height.toFloat())
                    val nx = -dy / len * long
                    val ny = dx / len * long
                    for (p in listOf(a, b)) {
                        drawLine(color, Offset(p.x - nx, p.y - ny), Offset(p.x + nx, p.y + ny), strokeWidth = thin * if (sel) 1.5f else 1f)
                    }
                    if (sel) {
                        drawLine(
                            color.copy(alpha = 0.6f), Offset(a.x, a.y), Offset(b.x, b.y), strokeWidth = thin,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f * density, 6f * density)),
                        )
                    }
                }
            }
            for ((h, p) in LocalLogic.handles(t, m, sel)) {
                val r = if (h == LocalHandle.MOVE) pin else pin * 0.7f
                drawCircle(Color.Black.copy(alpha = 0.5f), r + thin, Offset(p.x, p.y))
                drawCircle(color, r, Offset(p.x, p.y))
            }
        }
    }
}

private fun DrawScope.shape(kind: LocalKind, color: Color, c: Vec2, rx: Float, ry: Float, style: Stroke) {
    val at = Offset(c.x - rx, c.y - ry)
    val size = Size(2 * rx, 2 * ry)
    when (kind) {
        LocalKind.RECT -> drawRoundRect(color, at, size, CornerRadius(0.25f * min(rx, ry)), style)
        LocalKind.DIAMOND -> drawPath(
            Path().apply {
                moveTo(c.x, c.y - ry)
                lineTo(c.x + rx, c.y)
                lineTo(c.x, c.y + ry)
                lineTo(c.x - rx, c.y)
                close()
            },
            color, style = style,
        )
        else -> drawOval(color, at, size, style = style)
    }
}

private val MASK_BLUE = Color(0xFF2D8CFF)

/** Tô kín vùng tự vẽ [m] lên màn hình, một lớp mờ nên nét chồng nhau không đậm lên. */
private fun DrawScope.drawStrokes(t: ViewTransform, m: LocalMask, live: LocalStroke? = null) {
    drawContext.canvas.saveLayer(Rect(Offset.Zero, size), Paint().apply { alpha = 0.45f })
    for (s in if (live != null) m.strokes + live else m.strokes) {
        val p = s.points()
        if (p.isEmpty()) continue
        val r = s.r * max(t.imageW, t.imageH) * t.scale
        val blend = if (s.mode == StrokeMode.ERASE) BlendMode.Clear else BlendMode.SrcOver
        val path = Path()
        for (i in 0 until p.size / 2) {
            val c = LocalLogic.screen(t, p[2 * i] + m.ax, p[2 * i + 1] + m.ay)
            if (i == 0) path.moveTo(c.x, c.y) else path.lineTo(c.x, c.y)
        }
        if (s.mode == StrokeMode.FILL) {
            path.close()
            drawPath(path, MASK_BLUE)
        } else if (p.size == 2) {
            val c = LocalLogic.screen(t, p[0] + m.ax, p[1] + m.ay)
            drawCircle(MASK_BLUE, r, Offset(c.x, c.y), blendMode = blend)
        }
        drawPath(path, MASK_BLUE, style = Stroke(2 * r, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = blend)
    }
    drawContext.canvas.restore()
}

/**
 * Lớp vẽ vùng [mask]: một ngón vẽ, nhấc tay là ghi nét ([onStroke]), hai ngón phóng to và dời ảnh. Vùng đang có tô xanh
 * mờ để thấy chỗ nào đã lấy.
 */
@Composable
fun LocalDrawOverlay(tools: ToolState, draw: LocalDraw, imageW: Int, imageH: Int, mask: LocalMask, onStroke: (LocalStroke) -> Unit) {
    val density = LocalDensity.current.density
    var view by remember { mutableStateOf(IntSize.Zero) }
    var finger by remember { mutableStateOf<Offset?>(null) }
    var live by remember { mutableStateOf<LocalStroke?>(null) }
    val cur by rememberUpdatedState(mask)
    val done by rememberUpdatedState(onStroke)
    fun transform() = ViewTransform(view.width, view.height, imageW, imageH, tools.zoom, tools.panX, tools.panY)
    fun radius() = if (draw.mode == StrokeMode.FILL) 3f * density else BrushLogic.radiusScreenPx(draw.size, density)
    Canvas(
        Modifier.fillMaxSize().semantics { contentDescription = "Vẽ vùng" }.onSizeChanged { view = it }.pointerInput(imageW, imageH) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                if (view.width == 0 || view.height == 0) return@awaitEachGesture
                val r = radius() / transform().scale
                val pts = ArrayList<Vec2>()
                pts += transform().toImage(down.position.x, down.position.y)
                finger = down.position
                var multi = false
                do {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.size >= 2) {
                        multi = true
                        finger = null
                        live = null
                        val centroid = event.calculateCentroid()
                        val pan = event.calculatePan()
                        if (centroid.isSpecified) {
                            tools.setView(
                                transform().withGesture(
                                    Vec2(centroid.x - pan.x, centroid.y - pan.y), Vec2(centroid.x, centroid.y), event.calculateZoom(),
                                ),
                            )
                        }
                    } else if (!multi && pressed.size == 1 && pressed[0].positionChange() != Offset.Zero) {
                        finger = pressed[0].position
                        pts += transform().toImage(pressed[0].position.x, pressed[0].position.y)
                        live = LocalLogic.stroke(cur, draw.mode, pts, r, imageW, imageH)
                    }
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
                finger = null
                live = null
                if (!multi) LocalLogic.stroke(cur, draw.mode, pts, r, imageW, imageH)?.let(done)
            }
        },
    ) {
        if (view.width == 0 || view.height == 0) return@Canvas
        drawStrokes(transform(), mask, live)
        finger?.takeIf { draw.mode != StrokeMode.FILL }?.let {
            drawCircle(Color.Black.copy(alpha = 0.6f), radius() + 1.5f, it, style = Stroke(4f))
            drawCircle(Color.White, radius(), it, style = Stroke(2.5f))
        }
    }
}

/** Bảng khi đang vẽ: kiểu nét, cỡ cọ, Xong. */
@Composable
private fun DrawPanel(draw: LocalDraw, mask: LocalMask, onDone: () -> Unit) {
    val full = mask.strokes.size >= LocalMath.MAX_STROKES
    NoteText(
        when {
            full -> "Vùng này đã đủ ${LocalMath.MAX_STROKES} nét. Bấm Xong, cần thêm thì tạo vùng vẽ mới."
            draw.mode == StrokeMode.FILL -> "Khoanh một vòng quanh chỗ cần chỉnh, nhấc tay là lấy cả bên trong."
            else -> "Một ngón vẽ, hai ngón phóng to và dời ảnh."
        },
        error = full,
    )
    if (draw.mode != StrokeMode.FILL) {
        LabeledSlider("Cỡ cọ", draw.size * 100f, 0f..100f, (draw.size * 100f).roundToInt().toString(), onChange = { draw.size = it / 100f })
    }
    ToolStrip(
        listOf(
            ToolItem(Icons.Filled.Brush, "Tô", selected = draw.mode == StrokeMode.PAINT) { draw.mode = StrokeMode.PAINT },
            ToolItem(Icons.Filled.Gesture, "Khoanh", selected = draw.mode == StrokeMode.FILL) { draw.mode = StrokeMode.FILL },
            ToolItem(Icons.Filled.AutoFixNormal, "Tẩy", selected = draw.mode == StrokeMode.ERASE, enabled = mask.strokes.isNotEmpty()) {
                draw.mode = StrokeMode.ERASE
            },
        ),
    )
    PillRow { Pill("Xong", strong = true, icon = Icons.Filled.Check, onClick = onDone) }
}

/** Hàng chấm màu để chọn nhanh sắc phủ. */
@Composable
private fun ToneRow(mask: LocalMask, onPick: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp)) {
        for ((name, hue) in TONES) {
            val on = mask.color != 0f && mask.colorHue == hue
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable { onPick(hue) }
                    .semantics {
                        contentDescription = name
                        this.selected = on
                    }
                    .padding(7.dp).border(if (on) 3.dp else 1.dp, if (on) Color.White else Color(0x55FFFFFF), CircleShape)
                    .padding(if (on) 5.dp else 3.dp).background(Color.hsv(hue, 0.75f, 0.95f), CircleShape),
            )
        }
    }
}

/**
 * Bảng chỉnh theo vùng: thêm vùng theo hình có sẵn hoặc tự vẽ (tối đa 4), chọn vùng, rồi một thanh kéo cho mục đang chọn.
 * [aspect] = rộng / cao của ảnh, để vùng tròn mới tròn thật.
 */
@Composable
fun LocalPanel(
    edits: LocalEdits,
    masks: List<LocalMask>,
    selected: Int?,
    aspect: Float,
    item: Int,
    onItem: (Int) -> Unit,
    onSelect: (Int?) -> Unit,
    draw: LocalDraw = remember { LocalDraw() },
    onDrawDone: () -> Unit = {},
) {
    val i = selected?.takeIf { it in masks.indices }
    if (draw.on && i != null && masks[i].kind == LocalKind.DRAWN) {
        DrawPanel(draw, masks[i]) {
            draw.on = false
            onDrawDone()
            if (masks[i].strokes.isEmpty()) {
                edits.removeLocal(i)
                onSelect(null)
            }
        }
        return
    }
    if (i == null) {
        NoteText(
            if (masks.isEmpty()) {
                "Tròn hợp với mặt, dải hợp với trời, tự vẽ để lấy đúng áo, tóc, lá cây. Mỗi ảnh tối đa ${LocalMath.MAX_LOCALS} vùng."
            } else {
                "Chọn một vùng ở dưới hoặc chạm chấm giữa của vùng trên ảnh."
            },
        )
    } else {
        val cur = masks[i]
        var draft by remember(i) { mutableStateOf<LocalMask?>(null) }
        val m = draft ?: cur
        val it = LOCAL_ITEMS[item.coerceIn(LOCAL_ITEMS.indices)].takeIf { t -> t.shown(m) } ?: LOCAL_ITEMS.first()
        if (it === PAINT) {
            ToneRow(m) { hue -> edits.commitLocal(i, cur.copy(colorHue = hue, color = if (cur.color == 0f) 40f else cur.color)) }
        }
        LabeledSlider(
            it.label, it.get(m), it.range, it.get(m).roundToInt().toString(),
            onChange = { v ->
                val next = it.set(draft ?: cur, v)
                draft = next
                edits.dragLocal(i, next)
            },
            onDone = {
                draft?.let { d -> edits.commitLocal(i, d) }
                draft = null
            },
            origin = 0f,
        )
        ToolStrip(
            LOCAL_ITEMS.mapIndexedNotNull { k, t ->
                if (!t.shown(m)) return@mapIndexedNotNull null
                val edited = t.base != null && t.get(m) != t.base
                ToolItem(t.icon, t.label, selected = t === it, edited = edited) { onItem(k) }
            } + (if (m.kind == LocalKind.DRAWN) listOf(ToolItem(Icons.Filled.Brush, "Vẽ tiếp") { draw.start() }) else emptyList()) + ToolItem(Icons.Filled.Flip, "Phía ngoài", selected = m.invert) { edits.commitLocal(i, cur.copy(invert = !m.invert)) } +
                ToolItem(Icons.Filled.Delete, "Xóa vùng") {
                    edits.removeLocal(i)
                    onSelect(null)
                },
        )
    }
    PillRow {
        masks.forEachIndexed { k, mask -> Pill(LocalLogic.label(mask, k), selected = k == i) { onSelect(k) } }
        val room = masks.size < LocalMath.MAX_LOCALS
        fun add(mask: LocalMask) {
            edits.addLocal(mask)
            onSelect(masks.size)
        }
        Pill("Tự vẽ", icon = Icons.Filled.Brush, enabled = room) {
            add(LocalMask.newDrawn())
            draw.start()
        }
        Pill("Vùng tròn", icon = Icons.Filled.Add, enabled = room) { add(LocalMask.newRadial(aspect)) }
        Pill("Vùng dải", icon = Icons.Filled.Add, enabled = room) { add(LocalMask.newLinear()) }
        Pill("Chữ nhật", icon = Icons.Filled.Add, enabled = room) { add(LocalMask.newShape(LocalKind.RECT, aspect)) }
        Pill("Hình thoi", icon = Icons.Filled.Add, enabled = room) { add(LocalMask.newShape(LocalKind.DIAMOND, aspect)) }
        Pill("Vệt thẳng", icon = Icons.Filled.Add, enabled = room) { add(LocalMask.newBand()) }
    }
}
