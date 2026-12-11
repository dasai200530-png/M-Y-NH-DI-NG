package com.tetherlut.app.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tetherlut.R
import kotlin.math.roundToInt

private val AMBER = Color(0xFFFFB300)
private val GRAB = 48.dp

/**
 * Vạch ngang kéo được cho "Chỉnh điểm bắt đầu" của Kéo chân. [yNorm] = y chuẩn hóa (0..1, theo chiều cao ảnh đã xoay)
 * của điểm bắt đầu; kéo vạch (vùng chạm cao 48dp quanh vạch), nhả tay → [onCommit] với y mới (một lần, một mục lịch
 * sử). Ảnh ([imageW]×[imageH]) vừa khít khung như PreviewRenderer; chỉ chạm vùng quanh vạch mới bị chặn, nên vuốt
 * chuyển ảnh và giữ-xem-gốc ở chỗ khác vẫn chạy.
 */
@Composable
fun LegStartHandle(imageW: Int, imageH: Int, yNorm: Float, onCommit: (Float) -> Unit, modifier: Modifier = Modifier) {
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    // Giữ giá trị vừa kéo tới khi yNorm (đã ghi) đổi theo, để vạch không nháy về chỗ cũ.
    var dragged by remember(yNorm) { mutableStateOf<Float?>(null) }
    val commit by rememberUpdatedState(onCommit)
    val shown = (dragged ?: yNorm).coerceIn(0f, 1f)
    Box(modifier.fillMaxSize().onSizeChanged { viewSize = it }) {
        if (viewSize.width <= 0 || viewSize.height <= 0 || imageW <= 0 || imageH <= 0) return@Box
        val t = ViewTransform(viewSize.width, viewSize.height, imageW, imageH)
        val lineY = t.toScreen(0f, shown * imageH).y
        Canvas(Modifier.fillMaxSize()) {
            drawLine(
                AMBER, Offset(0f, lineY), Offset(size.width, lineY), strokeWidth = 4f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(24f, 14f)),
            )
            drawCircle(AMBER, radius = 14f, center = Offset(size.width / 2f, lineY), style = Stroke(4f))
        }
        Text(
            stringResource(R.string.leg_start_label),
            color = Color.White,
            fontSize = 11.sp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset { IntOffset(8, (lineY - 26.dp.toPx()).roundToInt().coerceAtLeast(0)) }
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(GRAB)
                .offset { IntOffset(0, (lineY - GRAB.toPx() / 2f).roundToInt()) }
                .pointerInput(imageW, imageH, viewSize, yNorm) {
                    var cur = 0f
                    detectVerticalDragGestures(
                        onDragStart = { cur = dragged ?: yNorm },
                        onVerticalDrag = { change, amount ->
                            change.consume()
                            val scale = ViewTransform(viewSize.width, viewSize.height, imageW, imageH).scale
                            cur = (cur + amount / scale / imageH).coerceIn(0f, 1f)
                            dragged = cur
                        },
                        onDragEnd = { commit(cur) },
                        onDragCancel = { dragged = null },
                    )
                },
        )
    }
}
