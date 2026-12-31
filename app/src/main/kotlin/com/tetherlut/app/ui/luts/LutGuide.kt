package com.tetherlut.app.ui.luts

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Từng phần của hướng dẫn: tiêu đề và nội dung. */
internal val LUT_GUIDE = listOf(
    "1. Lấy ở đâu" to
        "Bấm Tìm trên mạng ở dưới, hoặc tự tìm \"free LUT .cube Rec.709 photo\". Trang bán LUT thường có gói miễn phí để " +
        "thử. Bạn bè dùng Premiere, DaVinci Resolve, CapCut máy tính cũng xuất được tệp .cube gửi cho bạn.",
    "2. Tải về điện thoại" to
        "Tệp đúng có đuôi .cube, hoặc .zip bên trong có .cube. Tệp .xmp, .dng, .lrtemplate là preset của Lightroom, không " +
        "phải LUT nên app không đọc được.",
    "3. Thêm vào app" to
        "Cách nhanh: mở tệp ngay trong trình duyệt, Zalo hay app Tệp rồi chọn TetherLUT. Cách khác: bấm Chọn tệp đã tải, " +
        "chọn được nhiều tệp một lần. LUT vào đúng nhóm đang mở.",
    "Chọn đúng loại" to
        "Ảnh JPEG thường cần LUT ghi Rec.709 hoặc sRGB. LUT ghi S-Log, V-Log, C-Log, F-Log, Log to Rec.709 là để cho video " +
        "quay chế độ Log: áp lên ảnh thường sẽ gắt và cháy màu.",
    "Màu gắt quá" to "Kéo Cường độ LUT xuống 40 tới 70. Hầu hết LUT được làm cho video nên để 100 thường quá tay với ảnh người.",
    "Chưa muốn tải gì" to
        "App có sẵn các nhóm Thiên nhiên, Chân dung nữ, Chân dung nam, Phố, Đêm, Đồ ăn, Đen trắng. Thích màu của một tấm " +
        "ảnh thì dùng Bắt chước màu ở thẻ Màu, app tự làm ra LUT từ ảnh đó.",
    "Bản quyền" to "LUT mua thường chỉ cho một người dùng. Đừng gửi kèm trong combo cho người khác nếu gói đó không cho phép.",
)

@Composable
fun LutGuideDialog(onDismiss: () -> Unit, onPick: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Thêm LUT màu") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((title, body) in LUT_GUIDE) Column {
                    Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text(body, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onPick()
            }) { Text("Chọn tệp đã tải") }
        },
        dismissButton = { TextButton(onClick = { searchLuts(context) }) { Text("Tìm trên mạng") } },
    )
}

private fun searchLuts(context: Context) {
    val url = Uri.parse("https://www.google.com/search").buildUpon().appendQueryParameter("q", "free LUT .cube Rec.709 photo").build()
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url))
    } catch (e: Exception) {
        Toast.makeText(context, "Máy không có trình duyệt", Toast.LENGTH_LONG).show()
    }
}
