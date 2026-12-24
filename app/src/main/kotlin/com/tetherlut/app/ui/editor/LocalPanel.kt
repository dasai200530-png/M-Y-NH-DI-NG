package com.tetherlut.app.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.vector.ImageVector
import com.tetherlut.edit.effects.LocalKind
import com.tetherlut.edit.effects.LocalMask
import com.tetherlut.edit.effects.LocalMath
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

private val Accent = Color(0xFF3D8BFF)

/** Ghi các vùng chỉnh: kéo chỉ xem trước, thả tay ghi một lần. */
interface LocalEdits {
    fun addLocal(mask: LocalMask)
    fun dragLocal(index: Int, mask: LocalMask)
    fun commitLocal(index: Int, mask: LocalMask)
    fun removeLocal(index: Int)
}

private class LocalItem(
    val label: String,
    val icon: ImageVector,
    val range: ClosedFloatingPointRange<Float>,
    val get: (LocalMask) -> Float,
    val set: (LocalMask, Float) -> LocalMask,
)

private val FULL = -100f..100f
private val LOCAL_ITEMS = listOf(
    LocalItem("Phơi sáng", Icons.Filled.Exposure, FULL, { it.exposure }) { m, v -> m.copy(exposure = v) },
    LocalItem("Tương phản", Icons.Filled.Contrast, FULL, { it.contrast }) { m, v -> m.copy(contrast = v) },
    LocalItem("Bão hòa", Icons.Filled.Opacity, FULL, { it.saturation }) { m, v -> m.copy(saturation = v) },
    LocalItem("Nhiệt độ", Icons.Filled.Thermostat, FULL, { it.warmth }) { m, v -> m.copy(warmth = v) },
    LocalItem("Viền mềm", Icons.Filled.BlurOn, 0f..100f, { it.feather * 100f }) { m, v -> m.copy(feather = v / 100f) },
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
                LocalKind.RADIAL -> {
                    val c = LocalLogic.screen(t, m.ax, m.ay)
                    val rx = m.bx * imageW * t.scale
                    val ry = m.by * imageH * t.scale
                    drawOval(color, Offset(c.x - rx, c.y - ry), Size(2 * rx, 2 * ry), style = Stroke(thin * if (sel) 1.5f else 1f))
                    if (sel) {
                        val k = 1f - m.feather.coerceIn(0f, 1f)
                        drawOval(
                            color.copy(alpha = 0.6f), Offset(c.x - rx * k, c.y - ry * k), Size(2 * rx * k, 2 * ry * k),
                            style = Stroke(thin, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f * density, 6f * density))),
                        )
                    }
                }
                LocalKind.LINEAR -> {
                    val a = LocalLogic.screen(t, m.ax, m.ay)
                    val b = LocalLogic.screen(t, m.bx, m.by)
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

/**
 * Bảng chỉnh theo vùng: thêm vùng tròn hoặc dải (tối đa 4), chọn vùng, rồi một thanh kéo cho mục đang chọn.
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
) {
    val i = selected?.takeIf { it in masks.indices }
    if (i == null) {
        NoteText(
            if (masks.isEmpty()) {
                "Vùng tròn hợp để làm sáng mặt, vùng dải hợp để chỉnh trời. Kéo chấm giữa để dời, chấm viền để đổi cỡ."
            } else {
                "Chọn một vùng ở dưới hoặc chạm chấm giữa của vùng trên ảnh."
            },
        )
    } else {
        val cur = masks[i]
        var draft by remember(i) { mutableStateOf<LocalMask?>(null) }
        val m = draft ?: cur
        val items = if (m.kind == LocalKind.RADIAL) LOCAL_ITEMS else LOCAL_ITEMS.dropLast(1)
        val it = items[item.coerceIn(items.indices)]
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
            items.mapIndexed { k, t ->
                val edited = t.range === FULL && t.get(m) != 0f
                ToolItem(t.icon, t.label, selected = t === it, edited = edited) { onItem(k) }
            } + ToolItem(Icons.Filled.Flip, "Phía ngoài", selected = m.invert) { edits.commitLocal(i, cur.copy(invert = !m.invert)) } +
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
        Pill("Vùng tròn", icon = Icons.Filled.Add, enabled = room) { add(LocalMask.newRadial(aspect)) }
        Pill("Vùng dải", icon = Icons.Filled.Add, enabled = room) { add(LocalMask.newLinear()) }
    }
}
