package com.tetherlut.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tetherlut.edit.beauty.FaceData
import com.tetherlut.edit.beauty.FaceMesh
import com.tetherlut.edit.beauty.Vec2
import kotlin.math.min
import kotlin.math.roundToInt

/** Vị trí huy hiệu số thứ tự khuôn mặt (thuần, test được). */
object FaceMarkerLayout {
    /** Góc trên-trái của hộp bao viền mặt (tọa độ chuẩn hóa 0..1 của ảnh). */
    fun anchor(face: FaceData): Vec2 {
        var x = Float.MAX_VALUE
        var y = Float.MAX_VALUE
        for (i in FaceMesh.OVAL) {
            x = min(x, face.landmarks[2 * i])
            y = min(y, face.landmarks[2 * i + 1])
        }
        return Vec2(x, y)
    }

    /** Điểm chuẩn hóa → điểm trong khung xem (ảnh vừa khít, giữ tỷ lệ, căn giữa như PreviewRenderer). */
    fun toView(p: Vec2, imageW: Int, imageH: Int, viewW: Float, viewH: Float): Vec2 {
        val scale = min(viewW / imageW, viewH / imageH)
        val w = imageW * scale
        val h = imageH * scale
        return Vec2((viewW - w) / 2f + p.x * w, (viewH - h) / 2f + p.y * h)
    }
}

private val BADGE = 24.dp

/**
 * Huy hiệu "1", "2", … ở góc trên viền từng khuôn mặt, vẽ chồng lên ảnh xem trước ([imageW]×[imageH] là kích thước
 * ảnh đang hiển thị). Không nhận chạm, nên không chặn giữ-xem-ảnh-gốc hay vuốt ảnh.
 */
@Composable
fun FaceMarkers(faces: List<FaceData>, imageW: Int, imageH: Int, selected: Int?, modifier: Modifier = Modifier) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val badgePx = with(LocalDensity.current) { BADGE.toPx() }
    Box(modifier.fillMaxSize().onSizeChanged { size = it }) {
        if (size == IntSize.Zero || imageW <= 0 || imageH <= 0) return@Box
        faces.forEachIndexed { k, face ->
            val p = FaceMarkerLayout.toView(
                FaceMarkerLayout.anchor(face), imageW, imageH, size.width.toFloat(), size.height.toFloat(),
            )
            val x = (p.x - badgePx / 2).coerceIn(0f, (size.width - badgePx).coerceAtLeast(0f))
            val y = (p.y - badgePx / 2).coerceIn(0f, (size.height - badgePx).coerceAtLeast(0f))
            val isSelected = k == selected
            Box(
                Modifier
                    .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                    .size(BADGE)
                    .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.6f), CircleShape)
                    .border(1.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${k + 1}",
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
