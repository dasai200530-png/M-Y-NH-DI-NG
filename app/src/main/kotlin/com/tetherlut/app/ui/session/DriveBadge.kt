package com.tetherlut.app.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tetherlut.app.drive.ItemUpload

private val DRIVE_GREY = Color(0xFF757575)
private val DRIVE_BLUE = Color(0xFF1976D2)
private val DRIVE_RED = Color(0xFFC62828)

/** Chấm trạng thái Drive ở góc dưới trái ô ảnh đã Lưu: ☁ xám = chờ, ☁ xanh = đã lên Drive, ⚠ đỏ = lỗi (chạm xem lý do). */
@Composable
internal fun BoxScope.DriveBadge(upload: ItemUpload, onFailedClick: (String) -> Unit) {
    if (upload == ItemUpload.NotQueued) return
    val (color, glyph) = when (upload) {
        ItemUpload.Done -> DRIVE_BLUE to "☁"
        is ItemUpload.Failed -> DRIVE_RED to "⚠"
        else -> DRIVE_GREY to "☁"
    }
    Box(
        Modifier
            .align(Alignment.BottomStart)
            .padding(4.dp)
            .size(18.dp)
            .background(color, CircleShape)
            .then(if (upload is ItemUpload.Failed) Modifier.clickable { onFailedClick(upload.reasonVi) } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, color = Color.White, fontSize = 11.sp)
    }
}
