package com.tetherlut.app.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.edit.crop.CropAspect
import com.tetherlut.edit.crop.CropCorner
import com.tetherlut.edit.crop.CropMath
import com.tetherlut.edit.crop.PhotoCrop
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/** Ảnh đặt vừa khung xem (chừa lề cho góc kéo): vị trí và cỡ theo điểm ảnh màn hình. */
private data class Fit(val left: Float, val top: Float, val w: Float, val h: Float)

private fun fitOf(view: IntSize, imageW: Int, imageH: Int, marginPx: Float): Fit? {
    if (view.width <= 0 || view.height <= 0 || imageW <= 0 || imageH <= 0) return null
    val s = min((view.width - 2 * marginPx) / imageW, (view.height - 2 * marginPx) / imageH)
    if (s <= 0f) return null
    val w = imageW * s
    val h = imageH * s
    return Fit((view.width - w) / 2f, (view.height - h) / 2f, w, h)
}

/**
 * Khung cắt trên ảnh (thay ảnh xem trước khi đang ở tab Cắt): ảnh xoay thẳng theo góc, vùng ngoài khung tối đi.
 * Kéo trong khung để dời, kéo góc để đổi cỡ (giữ tỉ lệ nếu đã chọn). Nhấc tay → [onDone] để ghi một mục lịch sử.
 * Ảnh ở đây chưa có màu đã chỉnh, chỉ để canh khung.
 */
@Composable
fun CropOverlay(image: Bitmap, crop: PhotoCrop, ratio: Float?, onChange: (PhotoCrop) -> Unit, onDone: () -> Unit) {
    val density = LocalDensity.current.density
    var view by remember { mutableStateOf(IntSize.Zero) }
    val bmp = remember(image) { image.asImageBitmap() }
    val cur by rememberUpdatedState(crop)
    val curRatio by rememberUpdatedState(ratio)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val iw = image.width
    val ih = image.height
    val margin = 20f * density
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { view = it }
            .pointerInput(iw, ih) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val fit = fitOf(view, iw, ih, margin) ?: return@awaitEachGesture
                    val start = cur
                    val l = fit.left + start.x * fit.w
                    val t = fit.top + start.y * fit.h
                    val r = l + start.w * fit.w
                    val b = t + start.h * fit.h
                    val p = down.position
                    val reach = 32f * density
                    val corners = listOf(
                        CropCorner.TL to Offset(l, t), CropCorner.TR to Offset(r, t),
                        CropCorner.BL to Offset(l, b), CropCorner.BR to Offset(r, b),
                    )
                    val corner = corners.map { (c, o) -> c to hypot(o.x - p.x, o.y - p.y) }
                        .filter { it.second <= reach }.minByOrNull { it.second }?.first
                    val inside = p.x in l..r && p.y in t..b
                    if (corner == null && !inside) return@awaitEachGesture
                    down.consume()
                    var total = Offset.Zero
                    var moved = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val c = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        val d = c.positionChange()
                        if (d != Offset.Zero) {
                            moved = true
                            total += d
                            val next = if (corner != null) {
                                val px = (c.position.x - fit.left) / fit.w
                                val py = (c.position.y - fit.top) / fit.h
                                CropMath.dragCorner(start, corner, px, py, curRatio, iw, ih)
                            } else {
                                CropMath.move(start, total.x / fit.w, total.y / fit.h)
                            }
                            change(next)
                            c.consume()
                        }
                    }
                    if (moved) done()
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val fit = fitOf(view, iw, ih, margin) ?: return@Canvas
            val center = Offset(fit.left + fit.w / 2f, fit.top + fit.h / 2f)
            val k = CropMath.fillScale(crop.angle, iw, ih)
            clipRect(fit.left, fit.top, fit.left + fit.w, fit.top + fit.h) {
                rotate(crop.angle, center) {
                    scale(k, k, center) {
                        drawImage(
                            bmp,
                            dstOffset = IntOffset(fit.left.roundToInt(), fit.top.roundToInt()),
                            dstSize = IntSize(fit.w.roundToInt(), fit.h.roundToInt()),
                        )
                    }
                }
            }
            val l = fit.left + crop.x * fit.w
            val t = fit.top + crop.y * fit.h
            val cw = crop.w * fit.w
            val ch = crop.h * fit.h
            val dim = Color.Black.copy(alpha = 0.6f)
            // Vùng ngoài khung cắt (trong ảnh) tối đi.
            drawRect(dim, Offset(fit.left, fit.top), Size(fit.w, (t - fit.top).coerceAtLeast(0f)))
            drawRect(dim, Offset(fit.left, t + ch), Size(fit.w, (fit.top + fit.h - t - ch).coerceAtLeast(0f)))
            drawRect(dim, Offset(fit.left, t), Size((l - fit.left).coerceAtLeast(0f), ch))
            drawRect(dim, Offset(l + cw, t), Size((fit.left + fit.w - l - cw).coerceAtLeast(0f), ch))
            // Lưới 3x3 và viền.
            val grid = Color.White.copy(alpha = 0.45f)
            for (i in 1..2) {
                drawLine(grid, Offset(l + cw * i / 3f, t), Offset(l + cw * i / 3f, t + ch), strokeWidth = 1f)
                drawLine(grid, Offset(l, t + ch * i / 3f), Offset(l + cw, t + ch * i / 3f), strokeWidth = 1f)
            }
            drawRect(Color.White, Offset(l, t), Size(cw, ch), style = Stroke(2f))
            // Góc kéo hình chữ L.
            val arm = 18f * density
            val sw = 4f * density
            for ((cx, cy, sx, sy) in listOf(
                listOf(l, t, 1f, 1f), listOf(l + cw, t, -1f, 1f), listOf(l, t + ch, 1f, -1f), listOf(l + cw, t + ch, -1f, -1f),
            )) {
                drawLine(Color.White, Offset(cx, cy), Offset(cx + sx * arm, cy), strokeWidth = sw)
                drawLine(Color.White, Offset(cx, cy), Offset(cx, cy + sy * arm), strokeWidth = sw)
            }
        }
    }
}

/** Bảng dưới của tab Cắt: tỉ lệ khung, thanh Xoay thẳng, Đặt lại. */
@Composable
fun CropPanel(
    crop: PhotoCrop,
    aspect: CropAspect,
    onAspect: (CropAspect) -> Unit,
    onAngle: (Float) -> Unit,
    onAngleDone: () -> Unit,
    onReset: () -> Unit,
) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CropAspect.entries.forEach { a ->
                FilterChip(selected = a == aspect, onClick = { onAspect(a) }, label = { Text(a.labelVi) })
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.crop_straighten), style = MaterialTheme.typography.bodyMedium)
            Slider(
                value = crop.angle,
                onValueChange = onAngle,
                onValueChangeFinished = onAngleDone,
                valueRange = -PhotoCrop.MAX_ANGLE..PhotoCrop.MAX_ANGLE,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Text(String.format(java.util.Locale.ROOT, "%.1f°", crop.angle), style = MaterialTheme.typography.bodyMedium)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.crop_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(enabled = !crop.isIdentity, onClick = onReset) { Text(stringResource(R.string.crop_reset)) }
        }
    }
}
