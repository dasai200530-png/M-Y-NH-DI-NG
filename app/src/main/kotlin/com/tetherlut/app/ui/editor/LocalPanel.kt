package com.tetherlut.app.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.unit.dp
import com.tetherlut.edit.effects.LocalKind
import com.tetherlut.edit.effects.LocalMask
import com.tetherlut.edit.effects.LocalMath
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

private val Accent = Color(0xFF3D8BFF)

/** Hai nút chọn chế độ của tab Chỉnh: cả ảnh hoặc theo vùng. */
@Composable
fun LocalModeRow(local: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(selected = !local, onClick = { onChange(false) }, label = { Text("Cả ảnh") })
        FilterChip(selected = local, onClick = { onChange(true) }, label = { Text("Theo vùng") })
    }
}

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
 * Bảng chỉnh theo vùng: thêm vùng tròn hoặc dải (tối đa 4), chọn vùng, bốn thanh chỉnh, viền mềm, đảo vùng, xóa.
 * [aspect] = rộng / cao của ảnh, để vùng tròn mới tròn thật.
 */
@Composable
fun LocalPanel(
    vm: EditorViewModel,
    masks: List<LocalMask>,
    selected: Int?,
    aspect: Float,
    onSelect: (Int?) -> Unit,
) {
    Column(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val full = masks.size >= LocalMath.MAX_LOCALS
            OutlinedButton(enabled = !full, onClick = {
                vm.addLocal(LocalMask.newRadial(aspect))
                onSelect(masks.size)
            }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Text("Vùng tròn")
            }
            OutlinedButton(enabled = !full, onClick = {
                vm.addLocal(LocalMask.newLinear())
                onSelect(masks.size)
            }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Text("Vùng dải")
            }
        }
        if (masks.isEmpty()) {
            Text(
                "Vùng tròn hợp để làm sáng mặt hoặc làm nổi chủ thể; vùng dải hợp để chỉnh trời. " +
                    "Kéo chấm giữa để dời, kéo chấm viền để đổi cỡ.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp),
            )
            return@Column
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            masks.forEachIndexed { i, m ->
                FilterChip(selected = i == selected, onClick = { onSelect(i) }, label = { Text(LocalLogic.label(m, i)) })
            }
        }
        val i = selected?.takeIf { it in masks.indices }
        if (i == null) {
            Text(
                "Chọn một vùng ở trên hoặc chạm chấm giữa của vùng trên ảnh.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp),
            )
            return@Column
        }
        val cur = masks[i]
        var draft by remember(i) { mutableStateOf<LocalMask?>(null) }
        val m = draft ?: cur
        val bar: @Composable (String, Float, ClosedFloatingPointRange<Float>, (LocalMask, Float) -> LocalMask) -> Unit =
            { label, value, range, set ->
                LocalBar(
                    label, value, range,
                    onChange = { v ->
                        val next = set(draft ?: cur, v)
                        draft = next
                        vm.dragLocal(i, next)
                    },
                    onDone = {
                        draft?.let { vm.commitLocal(i, it) }
                        draft = null
                    },
                )
            }
        bar("Phơi sáng", m.exposure, -100f..100f) { x, v -> x.copy(exposure = v) }
        bar("Tương phản", m.contrast, -100f..100f) { x, v -> x.copy(contrast = v) }
        bar("Bão hòa", m.saturation, -100f..100f) { x, v -> x.copy(saturation = v) }
        bar("Nhiệt độ", m.warmth, -100f..100f) { x, v -> x.copy(warmth = v) }
        if (m.kind == LocalKind.RADIAL) bar("Viền mềm", m.feather * 100f, 0f..100f) { x, v -> x.copy(feather = v / 100f) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Chỉnh phía ngoài", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(checked = m.invert, onCheckedChange = { vm.commitLocal(i, cur.copy(invert = it)) })
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = {
                vm.removeLocal(i)
                onSelect(null)
            }) { Text("Xóa vùng") }
        }
    }
}

@Composable
private fun LocalBar(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(92.dp))
        Slider(value = value, onValueChange = onChange, onValueChangeFinished = onDone, valueRange = range, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(value.roundToInt().toString(), style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(36.dp))
    }
}
