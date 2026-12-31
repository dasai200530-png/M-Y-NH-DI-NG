package com.tetherlut.app.ui.share

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tetherlut.app.TetherApp
import kotlinx.coroutines.launch

/** Dòng "SĐT khách" ở màn Gửi: thêm/sửa số, mở chat Zalo để gửi lại sau. */
@Composable
fun ClientContactRow(app: TetherApp, sessionId: String, phone: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var editing by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Filled.Phone, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            if (phone == null) "Chưa có SĐT/Zalo khách" else ClientContact.pretty(phone),
            modifier = Modifier.weight(1f),
            color = if (phone == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        )
        if (phone != null) {
            TextButton(onClick = { openZaloChat(context, app, phone) }) {
                Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null)
                Text(" Chat Zalo")
            }
        }
        TextButton(onClick = { editing = true }) { Text(if (phone == null) "Thêm" else "Sửa") }
    }
    if (editing) {
        PhoneDialog(
            initial = phone?.let(ClientContact::local).orEmpty(),
            onDismiss = { editing = false },
            onSave = { p ->
                editing = false
                app.scope.launch { app.repository.update(sessionId) { it.copy(clientPhone = p) } }
            },
        )
    }
}

@Composable
private fun PhoneDialog(initial: String, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val parsed = ClientContact.normalize(text)
    val bad = text.isNotBlank() && parsed == null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("SĐT / Zalo khách") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                isError = bad,
                label = { Text("Số điện thoại") },
                supportingText = { Text(if (bad) "Số chưa đúng" else "Chỉ lưu trong máy, để gửi lại ảnh sau") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            )
        },
        confirmButton = {
            TextButton(enabled = !bad, onClick = { onSave(parsed) }) { Text("Lưu") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        },
    )
}

/** Mở khung chat Zalo với khách (Zalo hoặc trình duyệt). */
fun openZaloChat(context: Context, app: TetherApp, phone: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ClientContact.zaloChatLink(phone))))
    } catch (e: Exception) {
        app.log("UI: mở chat Zalo lỗi ${e.javaClass.simpleName}")
        Toast.makeText(context, "Không mở được Zalo", Toast.LENGTH_SHORT).show()
    }
}

/** Mở tin nhắn SMS tới khách với nội dung [body]. */
fun openSms(context: Context, app: TetherApp, phone: String, body: String) {
    try {
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse(ClientContact.smsUri(phone))).putExtra("sms_body", body)
        context.startActivity(i)
    } catch (e: Exception) {
        app.log("UI: mở tin nhắn lỗi ${e.javaClass.simpleName}")
        Toast.makeText(context, "Không mở được tin nhắn", Toast.LENGTH_SHORT).show()
    }
}
