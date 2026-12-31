package com.tetherlut.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.app.ui.editor.Pill

/** Nút của một bước: mở trang web hoặc sao chép một giá trị. */
internal sealed interface StepAction {
    val label: String

    data class Open(override val label: String, val url: String) : StepAction
    data class Copy(override val label: String, val value: String?) : StepAction
}

internal class SetupStep(val title: String, val body: String, val actions: List<StepAction> = emptyList())

/** Trang trong Google Cloud / AI Studio mà hướng dẫn mở thẳng tới. */
internal object SetupLinks {
    const val NEW_PROJECT = "https://console.cloud.google.com/projectcreate"
    const val DRIVE_API = "https://console.cloud.google.com/apis/library/drive.googleapis.com"
    const val BRANDING = "https://console.cloud.google.com/auth/branding"
    const val AUDIENCE = "https://console.cloud.google.com/auth/audience"
    const val CLIENTS = "https://console.cloud.google.com/auth/clients"
    const val GEMINI_KEYS = "https://aistudio.google.com/apikey"
}

internal fun driveSteps(packageName: String, sha1: String?) = listOf(
    SetupStep(
        "Tạo project",
        "Đăng nhập Google Cloud bằng Gmail của bạn, đặt tên bất kỳ rồi bấm Create. Đã có project của khóa Gemini thì dùng luôn, bỏ qua bước này. Các bước sau nhớ để đúng project này ở góc trên trang.",
        listOf(StepAction.Open("Tạo project", SetupLinks.NEW_PROJECT)),
    ),
    SetupStep("Bật Google Drive API", "Bấm Enable.", listOf(StepAction.Open("Mở Drive API", SetupLinks.DRIVE_API))),
    SetupStep(
        "Điền thông tin app",
        "Bấm Get started: đặt tên app, chọn email của bạn, Audience chọn External, điền email liên hệ rồi Create.",
        listOf(StepAction.Open("Mở Branding", SetupLinks.BRANDING)),
    ),
    SetupStep(
        "Bấm Publish app",
        "Trong trang Audience, bấm Publish app rồi Confirm. App chỉ xin quyền với file do chính app tạo, là loại không nhạy cảm, nên không phải nộp hồ sơ xác minh.\n" +
            "Nút bị xám: bấm Add users, thêm Gmail bạn sẽ đăng nhập. Vẫn dùng được, nhưng cứ 7 ngày phải đăng nhập lại.",
        listOf(StepAction.Open("Mở Audience", SetupLinks.AUDIENCE)),
    ),
    SetupStep(
        "Khai báo điện thoại này",
        "Bấm Create client, chọn loại Android, dán Tên gói và SHA-1 rồi Create.\nTên gói: $packageName\nSHA-1: ${sha1 ?: "không đọc được"}",
        listOf(
            StepAction.Copy("Chép tên gói", packageName),
            StepAction.Copy("Chép SHA-1", sha1),
            StepAction.Open("Mở Clients", SetupLinks.CLIENTS),
        ),
    ),
    SetupStep("Đăng nhập", "Chờ khoảng 5 phút, rồi bấm Đăng nhập Google Drive ở trên. Điện thoại cần có Google Play services."),
)

internal fun geminiSteps() = listOf(
    SetupStep(
        "Lấy khóa miễn phí",
        "Đăng nhập Google, bấm Create API key rồi sao chép khóa. Gói Gemini trả tiền trong ứng dụng Gemini không kèm khóa này.",
        listOf(StepAction.Open("Mở AI Studio", SetupLinks.GEMINI_KEYS)),
    ),
    SetupStep("Dán khóa", "Dán vào ô ở trên, bấm Lưu khóa rồi Thử gợi ý màu. Phần này dùng được gói miễn phí."),
    SetupStep(
        "Chỉ khi cần AI sửa ảnh",
        "Model sửa ảnh không có gói miễn phí. Trong AI Studio, bấm Set up billing cạnh khóa để bật thanh toán, chờ vài phút rồi bấm Thử sửa ảnh. " +
            "Xóa vật thể ngay trên máy không cần khóa này.",
        listOf(StepAction.Open("Bật thanh toán", SetupLinks.GEMINI_KEYS)),
    ),
)

internal fun openLink(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        copyText(context, "link", url)
    }
}

internal fun copyText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, R.string.drive_copied, Toast.LENGTH_SHORT).show()
}

/** Các bước cài đặt có số; bấm vào số để đánh dấu đã làm. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SetupSteps(steps: List<SetupStep>) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var done by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        steps.forEachIndexed { i, step ->
            val ticked = i.toString() in done
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.surfaceContainerLowest).padding(end = 12.dp, bottom = 12.dp),
            ) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clickable(role = Role.Checkbox) { done = if (ticked) done.replace(i.toString(), "") else done + i }
                        .semantics {
                            contentDescription = "Bước ${i + 1}: ${step.title}"
                            stateDescription = if (ticked) "Đã làm" else "Chưa làm"
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(if (ticked) colors.primary else colors.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (ticked) {
                            Icon(Icons.Filled.Check, null, tint = colors.onPrimary, modifier = Modifier.size(18.dp))
                        } else {
                            Text("${i + 1}", color = colors.onPrimaryContainer, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Column(Modifier.weight(1f).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(step.title, fontWeight = FontWeight.Bold)
                    Text(step.body, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (step.actions.isNotEmpty()) {
                        FlowRow(
                            Modifier.padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            step.actions.forEach { a ->
                                when (a) {
                                    is StepAction.Open -> Pill(a.label, strong = true, icon = Icons.AutoMirrored.Filled.OpenInNew) { openLink(context, a.url) }
                                    is StepAction.Copy -> Pill(a.label, enabled = a.value != null, icon = Icons.Filled.ContentCopy) {
                                        copyText(context, a.label, a.value.orEmpty())
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
