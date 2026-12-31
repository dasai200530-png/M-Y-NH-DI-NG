package com.tetherlut.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** Thứ tự các nhóm trong Cài đặt (để test và để mọi nơi gọi cùng một tên). */
enum class SettingsGroupId(val title: String, val subtitle: String) {
    DISPLAY("Giao diện", "Chế độ ngoài nắng"),
    CAMERA("Máy ảnh", "Tách cảnh, cách nối Sony / Canon / Nikon"),
    COLOR("Màu (LUT)", "Bộ màu và mẫu ghép ảnh"),
    SEND("Gửi ảnh", "Google Drive, số ngày tự xóa"),
    LOGO("Logo", "Tệp logo, vị trí, khung cắt"),
    AI("AI", "Khóa Gemini, thử khóa, lượt dùng"),
    STORAGE("Bộ nhớ máy", "Dung lượng trống, dọn ảnh chưa lưu"),
    LOG("Nhật ký lỗi", "Gửi log, kiểm tra video, phiên bản"),
}

/** Một nhóm cài đặt: thẻ có icon, tên, dòng mô tả; chạm để mở hoặc gập. */
@Composable
fun SettingsGroup(
    id: SettingsGroupId,
    icon: ImageVector,
    initiallyOpen: Boolean = false,
    content: @Composable () -> Unit,
) {
    var open by rememberSaveable(id.name) { androidx.compose.runtime.mutableStateOf(initiallyOpen) }
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Column(Modifier.weight(1f)) {
                Text(id.title, style = MaterialTheme.typography.titleMedium)
                Text(id.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (open) "Gập" else "Mở",
            )
        }
        AnimatedVisibility(open) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { content() }
        }
    }
}
